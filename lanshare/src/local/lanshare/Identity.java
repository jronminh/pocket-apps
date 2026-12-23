package local.lanshare;

import java.io.IOException;

/** This phone's lasting key and the phones it has paired with, like SSH's known_hosts. */
interface Identity {
    /** The public key, encoded. */
    byte[] key();
    /** Signs with the private key, SHA256withECDSA. */
    byte[] sign(byte[] data) throws IOException;
    boolean knows(byte[] key);
    void trust(byte[] key, String name);
    /** True if a paired phone has this name. */
    boolean usesName(String name);
}
