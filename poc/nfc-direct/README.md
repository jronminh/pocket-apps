# NFC and Wi-Fi Direct proof of concept

A test app, not a product: package `local.nfcpoc`, left out of the root build, the checks
and the releases. It asks whether two phones can touch once and then exchange data without
sharing a network. It sends 50 MB of zeros, no real files, without encryption. The keys
exchanged by NFC are random bytes that only show that data goes both ways.

1. The receiver answers as an NFC card (HCE). The sender reads it, sends 91 bytes and gets
   91 bytes back, plus a new network name, password, TCP port and the receiver's addresses.
2. The sender tries those addresses first, in case the phones share a network.
3. If not, the receiver makes a Wi-Fi Direct network with that name and password and the
   sender joins it. Both remove it afterwards.

## Result, 2026-12-23

It works between a Galaxy S21 FE (Android 15, sender) and an LG G820N (Android 14,
LineageOS 21, receiver). Times count from the touch on the receiver.

| Case | Data connection | 50 MB received |
| --- | --- | --- |
| Sender's hotspot shared by both | 0.1 s | 3.6 s, 14 MB/s |
| No shared network | 6.1 s | 7.3 s, 43 MB/s |

An earlier run without a shared network, started over USB instead of by touch, reached 16 MB/s.
The other direction, other phones and Android 10 to 12 were not tried.

## Learned

- Wi-Fi must be on for Wi-Fi Direct, even without a network. A phone with only its hotspot
  on cannot use it. An app can only open the Wi-Fi panel.
- With targetSdk 29, joining failed while Location was off, although the permission was
  granted. With targetSdk 33 and `NEARBY_WIFI_DEVICES` it worked with Location off.
  That covers Android 13 and later. Older versions still need Location.
- A network stays when the app is stopped by force, and the next one then fails with
  "busy". Remove the old one first.
- Choosing the name and password in the app avoids the system's question about joining.
- About 1.5 s of the time without a shared network is a fixed wait in this app.

## Build

```sh
KEY=/tmp/nfcpoc.keystore bash poc/nfc-direct/build.sh out/nfc-poc.apk
```

Without touching, over adb: start one phone with `--ez go true`, read the `JOIN` line in
its log (tag `NfcPoc`), and start the other with `--es ssid`, `--es pass` and `--ei port`.
