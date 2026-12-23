#!/bin/bash
# Test the network code on this computer, without a phone. Needs a JDK.
set -euo pipefail
cd "$(dirname "$0")"
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT
javac --release 8 -Xlint:-options -encoding UTF-8 -d "$W" \
    src/local/lanshare/{Link,Peer,Names,Identity,Channel,Transfer,Engine}.java test/HostTest.java
java -Djava.io.tmpdir="$W" -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -cp "$W" local.lanshare.HostTest
