# Changelog

## v1.2
- Accept the captive portal's own TLS certificate (fixes sign-in failing on
  Fortinet portals that use a self-signed certificate).
- Android: watchdog alarm restarts the background service if the phone kills it.
- Android: heartbeat line in the Activity log so you can tell it's running.

## v1.1
- Trust self-signed certificates on internal campus addresses.

## v1.0
- First release. Auto-detects Fortinet, Sophos/Cyberoam, MikroTik and standard
  HTML login portals and signs back in automatically. Android, Windows, Linux.
