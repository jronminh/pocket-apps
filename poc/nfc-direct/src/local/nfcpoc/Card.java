package local.nfcpoc;

import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;

/** The receiving phone answers like a card. */
public class Card extends HostApduService {
    @Override public byte[] processCommandApdu(byte[] apdu, Bundle extras) {
        Main main = Main.shown;
        if (main == null) return new byte[] {0x6A, (byte) 0x82};
        if (apdu.length > 4 && apdu[1] == (byte) 0xA4) return new byte[] {(byte) 0x90, 0};
        if (apdu.length > 5 && apdu[0] == (byte) 0x80) return main.touched(apdu);
        return new byte[] {0x6D, 0};
    }
    @Override public void onDeactivated(int reason) { }
}
