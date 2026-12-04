package dev.earclean.preview;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Versioned encrypted stream. Each bounded frame and its position are authenticated. */
final class BackupCipher {
    private static final byte[] MAGIC = {'S', 'C', 'O', 'P', 'E', 1};
    private static final int FRAME = 256 * 1024;
    private static final int TAG = 16;
    private static final int ROUNDS = 600_000;

    private BackupCipher() {}

    static OutputStream encrypt(OutputStream target, char[] password) throws IOException {
        DataOutputStream out = new DataOutputStream(target);
        byte[] salt = new byte[16], prefix = new byte[8];
        SecureRandom random = new SecureRandom();
        random.nextBytes(salt);
        random.nextBytes(prefix);
        SecretKeySpec key = derive(password, salt);
        out.write(MAGIC);
        out.write(salt);
        out.write(prefix);
        return new OutputStream() {
            private final byte[] buffer = new byte[FRAME];
            private int used, counter;
            private boolean closed;

            @Override public void write(int value) throws IOException {
                buffer[used++] = (byte) value;
                if (used == buffer.length) frame(used);
            }

            @Override public void write(byte[] bytes, int offset, int length) throws IOException {
                while (length > 0) {
                    int copied = Math.min(length, buffer.length - used);
                    System.arraycopy(bytes, offset, buffer, used, copied);
                    used += copied;
                    offset += copied;
                    length -= copied;
                    if (used == buffer.length) frame(used);
                }
            }

            private void frame(int size) throws IOException {
                byte[] encrypted = transform(Cipher.ENCRYPT_MODE, key, prefix, counter++, size, buffer, size);
                out.writeInt(size);
                out.write(encrypted);
                used = 0;
            }

            @Override public void close() throws IOException {
                if (closed) return;
                closed = true;
                try (DataOutputStream stream = out) {
                    if (used > 0) frame(used);
                    frame(0);
                }
            }
        };
    }

    static InputStream decrypt(InputStream source, char[] password) throws IOException {
        DataInputStream in = new DataInputStream(source);
        byte[] magic = new byte[MAGIC.length], salt = new byte[16], prefix = new byte[8];
        in.readFully(magic);
        if (!Arrays.equals(magic, MAGIC)) throw new IOException("Unknown backup format");
        in.readFully(salt);
        in.readFully(prefix);
        SecretKeySpec key = derive(password, salt);
        return new InputStream() {
            private byte[] buffer = new byte[0];
            private int position, counter;
            private boolean ended;

            private boolean availableFrame() throws IOException {
                if (position < buffer.length) return true;
                if (ended) return false;
                int size = in.readInt();
                if (size < 0 || size > FRAME) throw new IOException("Invalid backup frame");
                byte[] encrypted = new byte[size + TAG];
                in.readFully(encrypted);
                buffer = transform(Cipher.DECRYPT_MODE, key, prefix, counter++, size, encrypted, encrypted.length);
                position = 0;
                if (size == 0) {
                    if (in.read() != -1) throw new IOException("Trailing backup data");
                    ended = true;
                }
                return !ended;
            }

            @Override public int read() throws IOException {
                return availableFrame() ? buffer[position++] & 0xff : -1;
            }

            @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                if (length == 0) return 0;
                if (!availableFrame()) return -1;
                int count = Math.min(length, buffer.length - position);
                System.arraycopy(buffer, position, bytes, offset, count);
                position += count;
                return count;
            }

            @Override public void close() throws IOException {
                in.close();
            }
        };
    }

    private static byte[] transform(int action, SecretKeySpec key, byte[] prefix, int counter,
                                    int size, byte[] input, int length) throws IOException {
        if (counter < 0) throw new IOException("Backup too large");
        byte[] nonce = ByteBuffer.allocate(12).put(prefix).putInt(counter).array();
        byte[] associatedData = ByteBuffer.allocate(MAGIC.length + 4).put(MAGIC).putInt(size).array();
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(action, key, new GCMParameterSpec(TAG * 8, nonce));
            cipher.updateAAD(associatedData);
            return cipher.doFinal(input, 0, length);
        } catch (GeneralSecurityException failure) {
            throw new IOException("Backup authentication failed", failure);
        }
    }

    private static SecretKeySpec derive(char[] password, byte[] salt) throws IOException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ROUNDS, 256);
        byte[] key = null;
        try {
            try {
                key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            } catch (NoSuchAlgorithmException legacyAndroid) {
                key = legacyDerive(password, salt);
            }
            return new SecretKeySpec(key, "AES");
        } catch (GeneralSecurityException failure) {
            throw new IOException("Backup key derivation unavailable", failure);
        } finally {
            spec.clearPassword();
            if (key != null) Arrays.fill(key, (byte) 0);
        }
    }

    // Android 23–25 lack the factory. A 256-bit PBKDF2 key needs exactly one SHA-256 block.
    private static byte[] legacyDerive(char[] password, byte[] salt) throws GeneralSecurityException {
        ByteBuffer utf8 = StandardCharsets.UTF_8.encode(CharBuffer.wrap(password));
        byte[] bytes = new byte[utf8.remaining()];
        utf8.get(bytes);
        Mac mac = Mac.getInstance("HmacSHA256");
        try {
            mac.init(new SecretKeySpec(bytes, "HmacSHA256"));
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
        byte[] state = mac.doFinal(ByteBuffer.allocate(salt.length + 4).put(salt).putInt(1).array());
        byte[] result = state.clone();
        for (int round = 1; round < ROUNDS; round++) {
            mac.update(state);
            mac.doFinal(state, 0);
            for (int i = 0; i < result.length; i++) result[i] ^= state[i];
        }
        Arrays.fill(state, (byte) 0);
        return result;
    }
}
