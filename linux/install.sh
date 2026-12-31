#!/usr/bin/env bash
# WiFi Auto Login - installer for Fedora (KDE Plasma). Run:  bash install.sh
set -e
cd "$(dirname "$0")"
BIN="$HOME/.local/bin/wifi-auto-login.py"
UNIT_DIR="$HOME/.config/systemd/user"

if [ "$1" = "--uninstall" ]; then
    systemctl --user disable --now wifi-auto-login.service 2>/dev/null || true
    rm -f "$UNIT_DIR/wifi-auto-login.service" "$BIN"
    command -v secret-tool >/dev/null && secret-tool clear app wifi-auto-login 2>/dev/null || true
    rm -rf "$HOME/.config/wifi-auto-login"
    systemctl --user daemon-reload
    echo "WiFi Auto Login removed (login details deleted)."
    exit 0
fi

mkdir -p "$HOME/.local/bin" "$UNIT_DIR"
install -m 755 wifi-auto-login.py "$BIN"

if ! command -v secret-tool >/dev/null; then
    echo "Installing secret-tool so the password can be kept in KDE Wallet (asks for your Fedora password)..."
    sudo dnf install -y libsecret || echo "Skipped - password will be stored in a private file instead."
fi

cat > "$UNIT_DIR/wifi-auto-login.service" <<EOF
[Unit]
Description=WiFi Auto Login (signs back in to college Wi-Fi)
After=graphical-session.target network-online.target

[Service]
ExecStart=/usr/bin/python3 $BIN
Restart=always
RestartSec=10

[Install]
WantedBy=default.target
EOF

python3 "$BIN" --setup
systemctl --user daemon-reload
systemctl --user enable --now wifi-auto-login.service
systemctl --user restart wifi-auto-login.service
echo
echo "  Done. It runs in the background and starts every time you log in."
echo "  Log:        ~/.config/wifi-auto-login/log.txt"
echo "  Status:     systemctl --user status wifi-auto-login"
echo "  Change pw:  bash install.sh   (again)"
echo "  Remove:     bash install.sh --uninstall"
