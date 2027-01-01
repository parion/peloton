#!/usr/bin/env bash
# Starts the companion now and every time you log in to this computer. Run it again if you move the project folder.
# Undo: systemctl --user disable --now switchback-companion   (the rides stay in ~/.local/share/switchback)
set -euo pipefail
cd "$(dirname "$0")/.."
unit="$HOME/.config/systemd/user/switchback-companion.service"
mkdir -p "$(dirname "$unit")"
cat > "$unit" <<UNIT
[Unit]
Description=Switchback companion: keeps a copy of every ride

[Service]
ExecStart=/usr/bin/python3 "$PWD/companion/server.py" --lan
Restart=always
RestartSec=10
NoNewPrivileges=yes

[Install]
WantedBy=default.target
UNIT
systemctl --user daemon-reload
systemctl --user enable switchback-companion
systemctl --user restart switchback-companion
sleep 1
systemctl --user --no-pager --lines=3 status switchback-companion
