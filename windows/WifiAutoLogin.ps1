<#
  WiFi Auto Login for Windows
  Checks the internet every 30 seconds. When the college Wi-Fi logs you out,
  it finds the login page and signs you back in.

  Setup.bat           -> first-time setup (asks for your login, starts with Windows)
  -Once               -> run one check and show what happens (for testing)
  -Uninstall          -> remove it
#>
param([switch]$Setup, [switch]$Uninstall, [switch]$Once, [string]$CheckUrl = "http://www.msftconnecttest.com/connecttest.txt")

$ErrorActionPreference = "Stop"
$Dir     = Join-Path $env:APPDATA "WifiAutoLogin"
$Config  = Join-Path $Dir "config.json"
$LogFile = Join-Path $Dir "log.txt"
$Startup = [Environment]::GetFolderPath("Startup") + "\WifiAutoLogin.vbs"
$Interval = 30
$UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

# This script only ever talks to the connectivity check (plain http) or the captive portal
# itself, which very often uses a self-signed certificate. Accept it so login can't be blocked.
if (-not ("WifiAuto.Cert" -as [type])) {
Add-Type @"
using System; using System.Net; using System.Net.Security; using System.Security.Cryptography.X509Certificates;
namespace WifiAuto { public static class Cert {
  public static bool Check(object s, X509Certificate c, X509Chain ch, SslPolicyErrors e) { return true; }
  public static void Install() { ServicePointManager.ServerCertificateValidationCallback = Check;
    ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072 | (SecurityProtocolType)768 | SecurityProtocolType.Tls; }
}}
"@
}
[WifiAuto.Cert]::Install()

function Log($msg) {
    $line = "{0}  {1}" -f (Get-Date -Format "dd MMM HH:mm:ss"), $msg
    if ($Once -or $Setup) { Write-Host $line }
    try {
        Add-Content -Path $LogFile -Value $line -Encoding UTF8
        if ((Get-Item $LogFile).Length -gt 200KB) { Get-Content $LogFile -Tail 500 | Set-Content $LogFile -Encoding UTF8 }
    } catch {}
}

# ------------------------------------------------------------------ HTTP
$script:Jar = New-Object System.Net.CookieContainer

function Fetch([Uri]$Url, [string]$Method = "GET", [string]$Data = $null, [string]$Referer = $null) {
    $req = [System.Net.HttpWebRequest]::Create($Url)
    $req.Method = $Method
    $req.AllowAutoRedirect = $false
    $req.Timeout = 10000; $req.ReadWriteTimeout = 10000
    $req.UserAgent = $UA
    $req.Accept = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    $req.CookieContainer = $script:Jar
    $req.Headers.Add("Cache-Control", "no-cache")
    if ($Referer) { $req.Referer = $Referer }
    if ($Data -ne $null -and $Method -eq "POST") {
        $bytes = [Text.Encoding]::UTF8.GetBytes($Data)
        $req.ContentType = "application/x-www-form-urlencoded"
        $req.ContentLength = $bytes.Length
        $s = $req.GetRequestStream(); $s.Write($bytes, 0, $bytes.Length); $s.Close()
    }
    try { $resp = $req.GetResponse() }
    catch [System.Net.WebException] {
        if ($_.Exception.Response) { $resp = $_.Exception.Response } else { throw }
    }
    $sr = New-Object IO.StreamReader($resp.GetResponseStream(), [Text.Encoding]::UTF8)
    $body = $sr.ReadToEnd(); $sr.Close()
    $r = [pscustomobject]@{ Code = [int]$resp.StatusCode; Location = $resp.Headers["Location"]; Body = $body; Url = $Url }
    $resp.Close()
    return $r
}

function Enc([string]$s) { [Uri]::EscapeDataString($s) }
function Dec([string]$s) { [System.Net.WebUtility]::HtmlDecode($s) }
function Resolve-Url([Uri]$base, [string]$rel) { New-Object Uri($base, (Dec $rel.Trim())) }

function Test-Online {
    $r = Fetch $CheckUrl
    if ($CheckUrl -like "*connecttest.txt") { return ($r.Code -eq 200 -and $r.Body -like "Microsoft Connect Test*") }
    return ($r.Code -eq 204)
}

# ------------------------------------------------------------------ page parsing
function Has-LoginForm($body) { ($body -match '(?i)type\s*=\s*["'']?password') -or ($body -match 'login\.xml') }

function Get-Attrs([string]$s) {
    $h = @{}
    foreach ($m in [regex]::Matches($s, '([a-zA-Z_:][-\w:.]*)(?:\s*=\s*(?:"([^"]*)"|''([^'']*)''|([^\s>]+)))?')) {
        $v = if ($m.Groups[2].Success) { $m.Groups[2].Value } elseif ($m.Groups[3].Success) { $m.Groups[3].Value } elseif ($m.Groups[4].Success) { $m.Groups[4].Value } else { "" }
        $h[$m.Groups[1].Value.ToLower()] = Dec $v
    }
    $h
}

function Parse-Forms([string]$body) {
    $forms = @()
    $fm = [regex]::Matches($body, '(?is)<form\b([^>]*)>(.*?)</form>')
    $pairs = @()
    foreach ($m in $fm) { $pairs += ,@($m.Groups[1].Value, $m.Groups[2].Value) }
    if ($pairs.Count -eq 0 -and (Has-LoginForm $body)) { $pairs += ,@("", $body) }
    foreach ($p in $pairs) {
        $fa = Get-Attrs $p[0]
        $f = [pscustomobject]@{ Name = $(if ($fa["name"]) { $fa["name"] } else { $fa["id"] }); Action = $fa["action"];
              Method = $(if ($fa["method"]) { $fa["method"].ToLower() } else { "get" }); Inputs = @(); HasPassword = $false }
        $inner = $p[1]
        foreach ($im in [regex]::Matches($inner, '(?i)<(input|button|select|textarea)\b([^>]*)>')) {
            $a = Get-Attrs $im.Groups[2].Value
            $tag = $im.Groups[1].Value.ToLower()
            $type = if ($a.ContainsKey("type")) { $a["type"].ToLower() } elseif ($tag -eq "button") { "submit" } elseif ($tag -eq "input") { "text" } else { $tag }
            $val = $a["value"]
            if ($tag -eq "select") {
                $end = $inner.ToLower().IndexOf("</select>", $im.Index + $im.Length)
                $opts = if ($end -gt 0) { $inner.Substring($im.Index + $im.Length, $end - $im.Index - $im.Length) } else { "" }
                $first = $null; $sel = $null
                foreach ($om in [regex]::Matches($opts, '(?i)<option\b([^>]*)>')) {
                    $oa = Get-Attrs $om.Groups[1].Value
                    $ov = if ($oa.ContainsKey("value")) { $oa["value"] } else { "" }
                    if ($first -eq $null) { $first = $ov }
                    if ($oa.ContainsKey("selected")) { $sel = $ov }
                }
                $val = if ($sel -ne $null) { $sel } elseif ($first -ne $null) { $first } else { "" }
            }
            if ($type -eq "password") { $f.HasPassword = $true }
            $f.Inputs += [pscustomobject]@{ Type = $type; Name = $a["name"]; Value = $val; Checked = $a.ContainsKey("checked") }
        }
        $forms += $f
    }
    ,$forms
}

function Follow($r) {
    for ($hop = 0; $hop -lt 6; $hop++) {
        $next = $null
        if ($r.Code -ge 300 -and $r.Code -lt 400 -and $r.Location) { $next = $r.Location }
        elseif (-not (Has-LoginForm $r.Body)) {
            $m = [regex]::Match($r.Body, '(?i)<meta[^>]+http-equiv\s*=\s*["'']?refresh[^>]*content\s*=\s*["''][^"'']*url\s*=\s*([^"''>]+)')
            if ($m.Success) { $next = $m.Groups[1].Value }
            else {
                $m = [regex]::Match($r.Body, '(?i)(?:window\.|document\.|top\.|self\.)?location(?:\.href)?\s*(?:=|\.replace\(|\.assign\()\s*["'']([^"'']+)["'']')
                if ($m.Success) { $next = $m.Groups[1].Value }
            }
        }
        if (-not $next) { return $r }
        $r = Fetch (Resolve-Url $r.Url $next) "GET" $null $r.Url.ToString()
    }
    $r
}

function Submit($page, $form, $fields) {
    $action = if (-not $form.Action -or $form.Action -like "javascript*") { $page.Url } else { Resolve-Url $page.Url $form.Action }
    $q = ($fields.GetEnumerator() | ForEach-Object { (Enc $_.Key) + "=" + (Enc ([string]$_.Value)) }) -join "&"
    if ($form.Method -eq "post") { $r = Fetch $action "POST" $q $page.Url.ToString() }
    else { $r = Fetch ([Uri](($action.ToString() -replace '\?.*$', '') + "?" + $q)) "GET" $null $page.Url.ToString() }
    for ($i = 0; $i -lt 4 -and $r.Code -ge 300 -and $r.Code -lt 400 -and $r.Location; $i++) {
        $r = Fetch (Resolve-Url $r.Url $r.Location) "GET" $null $r.Url.ToString()
    }
    $text = ($r.Body -replace '(?is)<script.*?</script>|<style.*?</style>', ' ' -replace '<[^>]+>', ' ' -replace '\s+', ' ').Trim()
    if ($text.Length -gt 160) { $text = $text.Substring(0, 160) + "..." }
    Log "Sent. Portal replied: $text"
    $true
}

# ------------------------------------------------------------------ portal types
function Login-Sophos($page, $user, $pass) {
    Log "Looks like a Sophos/Cyberoam login page"
    $base = New-Object Uri($page.Url, "/")
    $ms = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $r = Fetch (New-Object Uri($base, "login.xml")) "POST" ("mode=191&username=" + (Enc $user) + "&password=" + (Enc $pass) + "&a=$ms&producttype=0") $page.Url.ToString()
    $m = [regex]::Match($r.Body, '(?s)<message>\s*(?:<!\[CDATA\[)?(.*?)(?:\]\]>)?\s*</message>')
    if ($m.Success) { Log ("Portal says: " + $m.Groups[1].Value.Trim()) } else { Log "Sent (HTTP $($r.Code))" }
    $true
}

function Octal-Bytes([string]$s) {
    $out = New-Object System.Collections.Generic.List[byte]
    for ($i = 0; $i -lt $s.Length; $i++) {
        $c = $s[$i]
        if ($c -eq '\' -and $i + 1 -lt $s.Length -and [char]::IsDigit($s[$i + 1])) {
            $j = $i + 1; $v = 0
            while ($j -lt $s.Length -and $j -lt $i + 4 -and $s[$j] -ge '0' -and $s[$j] -le '7') { $v = $v * 8 + ([int]$s[$j] - 48); $j++ }
            $out.Add([byte]$v); $i = $j - 1
        } else { $out.Add([byte][int]$c) }
    }
    ,$out.ToArray()
}

function Login-Mikrotik($page, $user, $pass) {
    $m = [regex]::Match($page.Body, "hexMD5\(\s*'((?:\\[0-7]{1,3}|[^'])*)'\s*\+[^+]*\+\s*'((?:\\[0-7]{1,3}|[^'])*)'\s*\)")
    if (-not $m.Success) { return $false }
    Log "Looks like a MikroTik hotspot page"
    $bytes = (Octal-Bytes $m.Groups[1].Value) + [Text.Encoding]::GetEncoding("ISO-8859-1").GetBytes($pass) + (Octal-Bytes $m.Groups[2].Value)
    $hash = -join ([Security.Cryptography.MD5]::Create().ComputeHash([byte[]]$bytes) | ForEach-Object { $_.ToString("x2") })
    $form = (Parse-Forms $page.Body) | Where-Object { $_.Name -eq "sendin" } | Select-Object -First 1
    if (-not $form) { return $false }
    $fields = [ordered]@{}
    foreach ($in in $form.Inputs) { if ($in.Name) { $fields[$in.Name] = [string]$in.Value } }
    $fields["username"] = $user; $fields["password"] = $hash
    Submit $page $form $fields
}

function Login-Form($page, $user, $pass) {
    $form = (Parse-Forms $page.Body) | Where-Object { $_.HasPassword } | Select-Object -First 1
    if (-not $form) { return $false }
    $fields = [ordered]@{}; $userSet = $false; $submitSet = $false; $radios = @{}
    foreach ($in in $form.Inputs) {
        if (-not $in.Name) { continue }
        $t = $in.Type; $v = [string]$in.Value
        switch -regex ($t) {
            '^password$' { $fields[$in.Name] = $pass; break }
            '^hidden$'   { $fields[$in.Name] = $v; break }
            '^checkbox$' { $fields[$in.Name] = $(if ($v) { $v } else { "on" }); break }
            '^radio$'    { if (-not $radios[$in.Name] -or $in.Checked) { $fields[$in.Name] = $(if ($v) { $v } else { "on" }); $radios[$in.Name] = $true }; break }
            '^(submit|image)$' { if (-not $submitSet) { $fields[$in.Name] = $v; $submitSet = $true }; break }
            '^(button|reset|file)$' { break }
            '^(text|email|tel|number|textarea)$' { if (-not $userSet) { $fields[$in.Name] = $user; $userSet = $true } else { $fields[$in.Name] = $v }; break }
            default { $fields[$in.Name] = $v }
        }
    }
    if (-not $userSet) {
        foreach ($k in @($fields.Keys)) {
            if ($k -match '(?i)user|login|email|^uid$|^id$' -and -not $fields[$k]) { $fields[$k] = $user; break }
        }
    }
    Log ("Filling login form (" + (@($fields.Keys) -join ", ") + ")")
    Submit $page $form $fields
}

# ------------------------------------------------------------------ main check
function Check-And-Login($cfg, $pass) {
    $script:Jar = New-Object System.Net.CookieContainer
    try { $first = Fetch $CheckUrl } catch { return "nonet" }
    $online = if ($CheckUrl -like "*connecttest.txt") { $first.Code -eq 200 -and $first.Body -like "Microsoft Connect Test*" } else { $first.Code -eq 204 }
    if ($online) { return "online" }

    Log "Signed out by Wi-Fi (check returned $($first.Code)). Signing in..."
    try {
        $page = if ($cfg.portal) { Follow (Fetch ([Uri]$cfg.portal)) } else { Follow $first }
        Log "Login page: $($page.Url)"
        $u = $page.Url.ToString().ToLower()
        if ($u -like "*httpclient.html*" -or $page.Body -match 'login\.xml' -or $page.Url.Port -eq 8090) { $sent = Login-Sophos $page $cfg.user $pass }
        else {
            $sent = $false
            if ($page.Body -match 'hexMD5\(' -and $page.Body -match '(?i)sendin') { $sent = Login-Mikrotik $page $cfg.user $pass }
            if (-not $sent) { $sent = Login-Form $page $cfg.user $pass }
        }
        if (-not $sent) { Log "Couldn't find a login form on $($page.Url). Put the login page address in setup."; return "failed" }
        Start-Sleep -Milliseconds 1500
        if (Test-Online) { Log "Signed back in"; return "signedin" }
        Log "Still signed out after trying to log in"
        return "failed"
    } catch {
        Log "Login error: $($_.Exception.Message)"
        return "failed"
    }
}

function Load-Config {
    if (-not (Test-Path $Config)) { return $null }
    Get-Content $Config -Raw | ConvertFrom-Json
}

function Get-Pass($cfg) {
    if ($cfg.passPlainForTest) { return $cfg.passPlainForTest }
    $sec = ConvertTo-SecureString $cfg.pass   # DPAPI: only your Windows account on this laptop can decrypt it
    [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
}

# ------------------------------------------------------------------ setup / uninstall
if ($Uninstall) {
    Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" | Where-Object { $_.CommandLine -like "*WifiAutoLogin.ps1*" -and $_.ProcessId -ne $PID } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
    Remove-Item $Startup -ErrorAction SilentlyContinue
    Remove-Item $Dir -Recurse -Force -ErrorAction SilentlyContinue
    Write-Host "WiFi Auto Login removed (login details deleted)." -ForegroundColor Green
    exit
}

if ($Setup) {
    Write-Host ""
    Write-Host "  WiFi Auto Login - setup" -ForegroundColor Cyan
    Write-Host "  Your login is saved only on this laptop, encrypted to your Windows account."
    Write-Host ""
    New-Item -ItemType Directory -Force -Path $Dir | Out-Null
    $old = Load-Config
    $user = Read-Host "  Wi-Fi username / roll number$(if ($old) { " [$($old.user)]" })"
    if (-not $user -and $old) { $user = $old.user }
    $sec = Read-Host "  Wi-Fi password$(if ($old) { ' [press Enter to keep saved one]' })" -AsSecureString
    $enc = if ($sec.Length -gt 0) { ConvertFrom-SecureString $sec } elseif ($old) { $old.pass } else { "" }
    Write-Host "  Login page address - leave empty to auto-detect (recommended)."
    $portal = Read-Host "  Login page$(if ($old -and $old.portal) { " [$($old.portal)]" })"
    if (-not $portal -and $old) { $portal = $old.portal }
    if (-not $user -or -not $enc) { Write-Host "  Username and password are required." -ForegroundColor Red; Read-Host "  Press Enter to close"; exit 1 }
    [pscustomobject]@{ user = $user; pass = $enc; portal = $portal } | ConvertTo-Json | Set-Content $Config -Encoding UTF8

    $target = Join-Path $Dir "WifiAutoLogin.ps1"
    if ($PSCommandPath -ne $target) { Copy-Item $PSCommandPath $target -Force }
    "CreateObject(""WScript.Shell"").Run ""powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File """"$target"""""", 0, False" |
        Set-Content $Startup -Encoding ASCII
    # restart the background copy
    Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" | Where-Object { $_.CommandLine -like "*WifiAutoLogin.ps1*" -and $_.CommandLine -notlike "*-Setup*" -and $_.ProcessId -ne $PID } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
    Start-Process wscript.exe -ArgumentList "`"$Startup`""

    Write-Host ""
    Write-Host "  Testing now..." -ForegroundColor Cyan
    $cfg = Load-Config
    $res = Check-And-Login $cfg (Get-Pass $cfg)
    switch ($res) {
        "online"   { Write-Host "  You're connected. It will now run in the background and start with Windows." -ForegroundColor Green }
        "signedin" { Write-Host "  Signed you in! It will now run in the background and start with Windows." -ForegroundColor Green }
        "nonet"    { Write-Host "  No connection right now. It will keep trying in the background." -ForegroundColor Yellow }
        default    { Write-Host "  Couldn't sign in yet - see the log: $LogFile" -ForegroundColor Yellow }
    }
    Write-Host "  Log file: $LogFile"
    Write-Host ""
    Read-Host "  Press Enter to close"
    exit
}

# ------------------------------------------------------------------ run
$cfg = Load-Config
if (-not $cfg) { Write-Host "Not set up yet. Double-click Setup.bat first."; exit 1 }
$pass = Get-Pass $cfg

if ($Once) { $r = Check-And-Login $cfg $pass; Write-Host "RESULT=$r"; exit }

$mutex = New-Object Threading.Mutex($false, "Global\WifiAutoLoginRunning")
if (-not $mutex.WaitOne(0)) { exit }   # already running
Log "Started"
$fails = 0
while ($true) {
    $r = Check-And-Login $cfg $pass
    if ($r -eq "failed") { $fails++ } elseif ($r -ne "nonet") { $fails = 0 }
    $wait = if ($fails -ge 3) { 300 } else { $Interval }   # don't hammer the portal if the password is wrong
    Start-Sleep -Seconds $wait
}
