#!/bin/sh
set -eu
# The caller owns an empty private scratch directory.
cp backend/pom.xml "$1/"
cp -r backend/src "$1/"
(cd backend && ./mvnw -o -q -f "$1/pom.xml" -DskipTests compile)
python3 -B scripts/m514/instrument.py "$1"
