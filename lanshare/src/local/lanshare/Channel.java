package local.lanshare;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * An encrypted connection. Both phones make a key pair for this connection only (ECDH on P-256),
 * so others on the network cannot read along. It does not prove which phone is on the other side:
 * the user decides about each request.
 */
final class Channel {
    static final int MAX_FRAME = 1 << 20;
    private static final byte[] MAGIC = "LANSHARE5".getBytes(StandardCharsets.US_ASCII);
    /** Every encoded P-256 public key has this size and these first bytes. */
    private static final int KEY_SIZE = 91, KEY_HEADER = 27, NONCE_SIZE = 32, TAG = 16;

    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private Cipher seal, open;
    private SecretKeySpec sealKey, openKey;
    private long sent, received;
    private byte[] outBuffer = new byte[0], inBuffer = new byte[0];

    /** The body of the last frame. Valid until the next receive. */
    byte[] body = new byte[0];
    int length;

    Channel(Socket socket, boolean caller) throws IOException {
        this.socket = socket;
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 1 << 16));
        out = socket.getOutputStream();
        try {
            handshake(caller);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    private void handshake(boolean caller) throws IOException, GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair pair = generator.generateKeyPair();
        byte[] nonce = new byte[NONCE_SIZE];
        new SecureRandom().nextBytes(nonce);
        byte[] mine = join(pair.getPublic().getEncoded(), nonce);
        if (mine.length != KEY_SIZE + NONCE_SIZE) throw new IOException("Unexpected key format");

        out.write(join(MAGIC, mine));
        if (!Arrays.equals(MAGIC, read(MAGIC.length))) throw new IOException("Not LAN Share");
        byte[] theirs = read(mine.length);
        // Same curve, and not our own key sent back.
        if (!Arrays.equals(Arrays.copyOf(mine, KEY_HEADER), Arrays.copyOf(theirs, KEY_HEADER))
                || Arrays.equals(mine, theirs)) throw new IOException("Bad key");

        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(pair.getPrivate());
        agreement.doPhase(KeyFactory.getInstance("EC").generatePublic(
                new X509EncodedKeySpec(Arrays.copyOf(theirs, KEY_SIZE))), true);
        byte[] transcript = caller ? sha256(MAGIC, mine, theirs) : sha256(MAGIC, theirs, mine);
        // HKDF with SHA-256; each output fits in one block.
        byte[] secret = hmac(transcript, agreement.generateSecret());
        SecretKeySpec fromCaller = new SecretKeySpec(hmac(secret, label("caller")), "AES");
        SecretKeySpec fromOther = new SecretKeySpec(hmac(secret, label("other")), "AES");
        sealKey = caller ? fromCaller : fromOther;
        openKey = caller ? fromOther : fromCaller;
        seal = Cipher.getInstance("AES/GCM/NoPadding");
        open = Cipher.getInstance("AES/GCM/NoPadding");
    }

    void send(int type, byte[] data, int count) throws IOException {
        int size = 1 + count + TAG;
        if (size > MAX_FRAME) throw new IOException("Frame too large");
        if (outBuffer.length < 4 + size) outBuffer = new byte[4 + size];
        ByteBuffer.wrap(outBuffer).putInt(size);
        try {
            // A key is used for one direction of one connection, so a counter never repeats.
            seal.init(Cipher.ENCRYPT_MODE, sealKey, nonce(sent++));
            int n = seal.update(new byte[] {(byte) type}, 0, 1, outBuffer, 4);
            seal.doFinal(data, 0, count, outBuffer, 4 + n);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
        out.write(outBuffer, 0, 4 + size);
    }

    void send(int type) throws IOException {
        send(type, new byte[0], 0);
    }

    /** Reads one frame into body and length, and returns its type. */
    int receive() throws IOException {
        int size = in.readInt();
        if (size < 1 + TAG || size > MAX_FRAME) throw new IOException("Bad frame");
        if (inBuffer.length < size) {
            inBuffer = new byte[size];
            body = new byte[size];
        }
        in.readFully(inBuffer, 0, size);
        try {
            open.init(Cipher.DECRYPT_MODE, openKey, nonce(received++));
            length = open.doFinal(inBuffer, 0, size, body, 0) - 1;
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
        int type = body[0];
        System.arraycopy(body, 1, body, 0, length);
        return type;
    }

    /** Waits a moment for the next frame. Fails if the other side has left. */
    boolean waiting() throws IOException {
        socket.setSoTimeout(250);
        try {
            in.mark(1);
            if (in.read() < 0) throw new EOFException();
            in.reset();
            return true;
        } catch (SocketTimeoutException stillThere) {
            return false;
        } finally {
            socket.setSoTimeout(10000);
        }
    }

    private byte[] read(int count) throws IOException {
        byte[] data = new byte[count];
        in.readFully(data);
        return data;
    }

    private static GCMParameterSpec nonce(long counter) {
        return new GCMParameterSpec(TAG * 8, ByteBuffer.allocate(12).putInt(0).putLong(counter).array());
    }

    private static byte[] label(String text) {
        return ("lanshare " + text + "\u0001").getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static byte[] sha256(byte[]... parts) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(join(parts));
    }

    private static byte[] join(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) size += part.length;
        ByteBuffer all = ByteBuffer.allocate(size);
        for (byte[] part : parts) all.put(part);
        return all.array();
    }
}
