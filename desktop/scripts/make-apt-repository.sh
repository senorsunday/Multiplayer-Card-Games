#!/usr/bin/env bash
# Writes a signed apt repository for one .deb into the folder that holds it:
#   APT_SIGNING_KEY=<armored private key> scripts/make-apt-repository.sh <folder>
#
# The release workflow attaches these files to the GitHub release, and apt reads them from
# releases/latest/download. All files sit side by side there, so this is a "flat" repository.
set -euo pipefail

cd "$1"
name=multiplayer-card-games
debs=(./*.deb)
[ "${#debs[@]}" = 1 ] && [ -f "${debs[0]}" ] || { echo "expected exactly one .deb in $1" >&2; exit 1; }

GNUPGHOME=$(mktemp -d)
export GNUPGHOME
trap 'rm -rf "$GNUPGHOME"' EXIT
printf '%s\n' "$APT_SIGNING_KEY" | gpg --batch --quiet --import

rm -f Packages Packages.gz Release InRelease
# apt adds this name to the address as it is, and GitHub knows no "./".
apt-ftparchive packages . | sed 's|^Filename: \./|Filename: |' > Packages
gzip -9nk Packages
release=$(apt-ftparchive \
  -o APT::FTPArchive::Release::Origin="Multiplayer Card Games" \
  -o APT::FTPArchive::Release::Label="Multiplayer Card Games" \
  -o APT::FTPArchive::Release::Suite=stable \
  -o APT::FTPArchive::Release::Architectures=amd64 \
  release .)
printf '%s\n' "$release" | gpg --batch --yes --clearsign --digest-algo SHA512 --output InRelease
gpg --batch --yes --armor --export --output "$name.asc"
