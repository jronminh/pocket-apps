# LAN Share

Sends files and texts between Android phones on the same Wi-Fi or hotspot. Package
`local.lanshare`, Android 10 or later. No internet, account or Google Play services.

1. Open LAN Share on the phone that receives. It shows **Ready to receive**, and stays ready
   for 10 minutes after you leave it. Change the time in Settings. Removing the app from Recents
   or Stop in the notification ends it at once.
2. On the other phone, use Share in any app and pick LAN Share. For text, you can also select
   it and pick **Send to phone** in the menu next to Copy, in apps that use the system's menu.
3. Tap the name of the phone. The first time, check that both show the same code and tap
   **Codes match** on both. After that, everything is sent and saved without a question.

**Known phones** in the menu lists the phones that can send here and lets you forget one. Forget
it on both phones to pair again. Reinstalling the app makes a new key, so it has to pair again.

The transfer goes on after leaving the app or turning the screen off. Files are saved
in `Download/LAN Share`. Open received APK files from the Files app.

If no phone appears for five seconds, the app also asks every address on the network. Some
public networks keep phones apart, and then a hotspot on one of them works instead.

## How it works

Phones find each other with broadcasts on UDP port 47820 and connect over TCP. Each
connection makes new keys (ECDH P-256) and encrypts with AES-256-GCM. The
app remembers phones like SSH's known_hosts: each phone has a lasting key in the Android
Keystore and signs every connection with it. The code compared when pairing shows that no
device is in between. The app warns if a new phone uses the name of a paired one. Phones on
the network can see the name and a fixed number for the key while the app is open. The app
ignores the mobile network and VPNs.

`bash lanshare/test.sh` tests this part on a computer.
