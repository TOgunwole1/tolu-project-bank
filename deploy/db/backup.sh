#!/usr/bin/env bash
# Nightly logical backup of the bank database. Runs on the DB host (192.168.1.94) from cron:
#   15 2 * * * $HOME/bank-db/backup.sh >> $HOME/bank-db/backups/backup.log 2>&1
#
# Restore (into an empty database):
#   sudo docker exec -i bank-postgres pg_restore -U bank -d bank --clean --if-exists < bank-YYYY-MM-DD.dump
set -euo pipefail

BACKUP_DIR="${BACKUP_DIR:-$HOME/bank-db/backups}"
KEEP_DAYS="${KEEP_DAYS:-14}"
CONTAINER="${CONTAINER:-bank-postgres}"

mkdir -p "$BACKUP_DIR"
out="$BACKUP_DIR/bank-$(date +%F).dump"
tmp="$out.partial"

# -Fc = compressed custom format (use pg_restore to load it)
sudo -n docker exec "$CONTAINER" pg_dump -U bank -d bank -Fc > "$tmp"
mv "$tmp" "$out"
chmod 600 "$out"

find "$BACKUP_DIR" -name 'bank-*.dump' -mtime +"$KEEP_DAYS" -delete
echo "$(date -Is) backup ok: $out ($(stat -c %s "$out") bytes)"
