#!/usr/bin/env bash
# Backup the Spring/H2 data directory to a specified location. Assumes the app is stopped.
set -euo pipefail

BACKUPDIR="../minichatgpt-data"
DATAFILE="data/minichatgpt.mv.db"

usage() {
  cat <<EOF
Usage: $0 [-f DATAFILE] [-b BACKUPDIR] [-h]

  -f DATAFILE    path to data file (default: ${DATAFILE})
  -b BACKUPDIR   path to existing backup directory (default: ${BACKUPDIR})
  -h             show this help and exit

Example:
  $0 -f data/minichatgpt.mv.db -b ../minichatgpt-data
EOF
}

# parse options
while getopts ":f:b:h" opt; do
  case $opt in
    f) DATAFILE="$OPTARG" ;;
    b) BACKUPDIR="$OPTARG" ;;
    h) usage; exit 0 ;;
    \?) echo "Invalid option -$OPTARG" >&2; usage; exit 1 ;;
    :) echo "Option -$OPTARG requires an argument." >&2; usage; exit 1 ;;
  esac
done

# exit if either of those does not exist
if [ ! -f "$DATAFILE" ]; then
  echo "Error: Data file $DATAFILE not found. Ensure the Spring app has created the H2 database and is stopped." >&2
  exit 1
fi
if [ ! -d "$BACKUPDIR" ]; then
  echo "Error: Backup directory $BACKUPDIR not found. Please create it before running this script." >&2
  exit 1
fi

# perform the copy (preserve filename in the destination directory)
cp -f "$DATAFILE" "$BACKUPDIR/"
cd "$BACKUPDIR"
git add "$(basename "$DATAFILE")"
git commit -m "Backup $(date +'%Y-%m-%d %H:%M:%S')"

echo "Backed up $DATAFILE to $BACKUPDIR/"
