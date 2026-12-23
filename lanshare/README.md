# LAN Share

Sends files and texts between Android phones on the same Wi-Fi or hotspot. Package
`local.lanshare`, Android 10 or later. No internet, account, pairing or Google Play services.

There is one screen: a switch, the phones on this network, and a log.

1. Open LAN Share on both phones. While the switch is on, other phones can find this one, also
   after you leave the app. After a restart, or if Android ends the app, open it again.
2. Use Share in any app and pick LAN Share, or select text and pick **Send to phone** in the
   menu next to Copy, in apps that use the system's menu. Then tap a phone.
3. The other phone shows the request as a new line in its log, and as a notification that opens
   the log. **✓** takes it, **✕** declines it. Without an answer it ends after two minutes.

Nothing is sent or saved before ✓. Transfers go on after leaving the app, and several can run at
once. Files are saved in `Download/LAN Share`. Texts are kept in the log, in the app's own storage.
Tap a line that has ended to read it in full or to remove it, which keeps the file. The log keeps
50 lines. Open received APK files from the Files app.

If no phone appears for five seconds, the app also asks every address on the network. Some
public networks keep phones apart, and then a hotspot on one of them works instead.

## How it works

Phones find each other with broadcasts on UDP port 47820 and connect over TCP. Each
connection makes new keys (ECDH P-256) and encrypts with AES-256-GCM, so others on the network
cannot read along. **The app does not check who the other phone is.** Any phone on the network can
send a request under any name, and a device that actively gets in between could read a transfer.
Accept only what you expect. One phone can have five requests open here, and a transfer larger than
the size shown is stopped.

Version 5 does not work with earlier versions and has another signing key, so remove those first. `bash lanshare/test.sh` tests this part on a computer.
