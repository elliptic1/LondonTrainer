#!/bin/sh
set -eu
source="$SRCROOT/../app/src/main"
resources="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH"
mkdir -p "$resources/openings"
rsync -a --delete "$source/assets/openings/" "$resources/openings/"
cp "$source"/res/drawable-nodpi/piece_*.png "$source"/res/raw/fx_*.wav "$resources/"
