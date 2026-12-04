package dev.earclean.preview;

import android.content.Context;
import android.net.Uri;
import android.util.AtomicFile;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Portable profile and media snapshot. The archive never accepts filesystem paths. */
final class ScopeBackup {
    static final String EXTENSION = ".scope";
    private static final int MAX_PROFILES = 10_000;
    private static final int MAX_FILES = 100_000;

    static final class Prepared implements AutoCloseable {
        private final File staging;
        private final List<Profile> profiles = new ArrayList<>();
        int photos, videos;

        Prepared(File staging) { this.staging = staging; }
        int profileCount() { return profiles.size(); }

        @Override public void close() {
            File[] files = staging.listFiles();
            if (files != null) for (File file : files) file.delete();
            staging.delete();
        }
    }

    private static final class Profile {
        final String id, name;
        final boolean wasDefault;
        final List<Capture> captures = new ArrayList<>();
        File cover;

        Profile(String id, String name, boolean wasDefault) {
            this.id = id;
            this.name = name;
            this.wasDefault = wasDefault;
        }
    }

    private static final class Capture {
        final String name;
        final long modified;
        final EarSide ear;
        final File staged;
        final byte[] digest;

        Capture(String name, long modified, EarSide ear, File staged, byte[] digest) {
            this.name = name;
            this.modified = modified;
            this.ear = ear;
            this.staged = staged;
            this.digest = digest;
        }
    }

    private final Context context;
    private final CareProfiles profiles;

    ScopeBackup(Context context) {
        this.context = context.getApplicationContext();
        profiles = new CareProfiles(this.context);
    }

    void exportTo(Uri uri, char[] password) throws IOException {
        List<String> ids = profiles.ids();
        if (ids.isEmpty() || ids.size() > MAX_PROFILES) throw new IOException("Invalid profile count");
        OutputStream target = context.getContentResolver().openOutputStream(uri, "w");
        if (target == null) throw new IOException("Cannot open destination");
        try (OutputStream raw = new BufferedOutputStream(target);
             DataOutputStream out = new DataOutputStream(BackupCipher.encrypt(raw, password))) {
            out.writeInt(ids.size());
            int total = 0;
            for (String id : ids) {
                boolean isDefault = CareProfiles.DEFAULT.equals(id);
                out.writeUTF(isDefault ? profiles.defaultBackupId() : id);
                out.writeUTF(profiles.name(id));
                out.writeBoolean(isDefault);
                File cover = ProfileMasks.file(context, id);
                out.writeBoolean(cover.isFile());
                if (cover.isFile()) writeFile(out, cover);
                File directory = CaptureProvider.directory(context, id);
                File[] captures = directory.listFiles(file -> file.isFile() && CaptureProvider.isCapture(file.getName()));
                if (captures == null && directory.exists()) throw new IOException("Cannot list captures");
                if (captures != null && (total += captures.length) > MAX_FILES) throw new IOException("Too many captures");
                out.writeInt(captures == null ? 0 : captures.length);
                if (captures == null) continue;
                Arrays.sort(captures);
                for (File capture : captures) {
                    out.writeUTF(capture.getName());
                    out.writeLong(capture.lastModified());
                    out.writeUTF(EarSide.read(context, capture).name());
                    writeFile(out, capture);
                }
            }
        }
    }

    Prepared read(Uri uri, char[] password) throws IOException {
        File staging = new File(context.getCacheDir(), "scope-restore-" + UUID.randomUUID());
        if (!staging.mkdir()) throw new IOException("Cannot stage backup");
        Prepared prepared = new Prepared(staging);
        boolean complete = false;
        try {
            InputStream source = context.getContentResolver().openInputStream(uri);
            if (source == null) throw new IOException("Cannot open backup");
            try (InputStream raw = new BufferedInputStream(source);
                 DataInputStream in = new DataInputStream(BackupCipher.decrypt(raw, password))) {
                int count = count(in, MAX_PROFILES);
                if (count < 1) throw new IOException("Missing profiles");
                Set<String> ids = new HashSet<>();
                boolean defaultFound = false;
                for (int i = 0; i < count; i++) {
                    String id = in.readUTF(), name = in.readUTF();
                    boolean wasDefault = in.readBoolean();
                    if (!CareProfiles.isPersonalId(id) || !ids.add(id) || name.trim().isEmpty()
                            || (wasDefault && defaultFound)) throw new IOException("Invalid profile");
                    defaultFound |= wasDefault;
                    Profile profile = new Profile(id, name, wasDefault);
                    prepared.profiles.add(profile);
                    if (in.readBoolean()) {
                        profile.cover = new File(staging, "cover-" + i);
                        readFile(in, profile.cover, 64L * 1024 * 1024);
                    }
                    int files = count(in, MAX_FILES - prepared.photos - prepared.videos);
                    Set<String> names = new HashSet<>();
                    for (int j = 0; j < files; j++) {
                        String filename = in.readUTF();
                        long modified = in.readLong();
                        if (filename.length() > 200 || !CaptureProvider.isCapture(filename)
                                || !names.add(filename) || modified < 0) throw new IOException("Invalid capture");
                        EarSide ear;
                        try {
                            ear = EarSide.valueOf(in.readUTF());
                        } catch (IllegalArgumentException badEar) {
                            throw new IOException("Invalid ear label", badEar);
                        }
                        File file = new File(staging, "capture-" + i + "-" + j);
                        byte[] digest = readFile(in, file, Long.MAX_VALUE);
                        profile.captures.add(new Capture(filename, modified, ear, file, digest));
                        if (filename.endsWith(".mp4")) prepared.videos++;
                        else prepared.photos++;
                    }
                }
                if (in.read() != -1) throw new IOException("Unexpected backup contents");
            }
            complete = true;
            return prepared;
        } finally {
            if (!complete) prepared.close();
        }
    }

    private static final class Install {
        final String owner;
        final File source, target;
        final Capture capture;

        Install(String owner, File source, File target, Capture capture) {
            this.owner = owner;
            this.source = source;
            this.target = target;
            this.capture = capture;
        }
    }

    void restore(Prepared prepared) throws IOException {
        synchronized (ScopeBackup.class) {
            finishInterrupted();
            restoreLocked(prepared);
        }
    }

    private void restoreLocked(Prepared prepared) throws IOException {
        List<String> original = profiles.ids();
        String localDefault = profiles.savedDefaultBackupId();
        boolean newLibrary = profiles.isPristine();
        Profile preferred = null;
        if (newLibrary) {
            for (Profile entry : prepared.profiles) {
                if (entry.wasDefault) { preferred = entry; break; }
            }
        }
        List<String> restoredIds = new ArrayList<>();
        List<String> restoredNames = new ArrayList<>();
        List<Install> installs = new ArrayList<>();
        Set<File> targets = new HashSet<>();
        for (Profile entry : prepared.profiles) {
            String local = entry.id;
            if (entry == preferred || (preferred == null && original.contains(CareProfiles.DEFAULT)
                    && entry.id.equals(localDefault))) local = CareProfiles.DEFAULT;
            restoredIds.add(local);
            restoredNames.add(entry.name);
            File cover = ProfileMasks.file(context, local);
            if (entry.cover != null && !cover.exists()) installs.add(new Install(local, entry.cover, cover, null));
            File directory = CaptureProvider.directory(context, local);
            for (Capture capture : entry.captures) {
                File destination = new File(directory, capture.name);
                if (sameCapture(destination, capture)) continue;
                if (destination.exists() || targets.contains(destination)) {
                    destination = conflictFile(directory, capture);
                    if (sameCapture(destination, capture)) continue;
                    if (destination.exists()) throw new IOException("Conflicting capture");
                }
                if (!targets.add(destination)) throw new IOException("Repeated restore destination");
                installs.add(new Install(local, capture.staged, destination, capture));
            }
        }
        String transaction = UUID.randomUUID().toString();
        saveJournal(transaction, installs);
        try {
            Map<File, EarSide> ears = new HashMap<>();
            for (Install item : installs) {
                if (item.capture != null) ears.put(item.target, item.capture.ear);
            }
            EarSide.restore(context, ears);
            for (Install item : installs) {
                Capture capture = item.capture;
                install(item.source, item.target, capture == null ? -1 : capture.modified, transaction);
            }
            profiles.restoreIndex(restoredIds, restoredNames, preferred == null ? null : preferred.id,
                    newLibrary && preferred == null, transaction);
        } catch (IOException | RuntimeException failure) {
            rollback(installs, transaction);
            throw failure;
        }
        journal().delete();
    }

    private AtomicFile journal() {
        return new AtomicFile(new File(context.getFilesDir(), "restore.pending"));
    }

    private void saveJournal(String transaction, List<Install> installs) throws IOException {
        AtomicFile journal = journal();
        FileOutputStream stream = journal.startWrite();
        try {
            DataOutputStream out = new DataOutputStream(stream);
            out.writeUTF(transaction);
            out.writeInt(installs.size());
            for (Install plan : installs) {
                out.writeUTF(plan.owner);
                out.writeUTF(plan.capture == null ? "" : plan.target.getName());
            }
            out.flush();
            journal.finishWrite(stream);
        } catch (IOException | RuntimeException failure) {
            journal.failWrite(stream);
            throw failure;
        }
    }

    // Startup runs this before galleries can access files left by an interrupted restore.
    void finishInterrupted() throws IOException {
        synchronized (ScopeBackup.class) {
            List<Install> installs = new ArrayList<>();
            String transaction;
            try (DataInputStream in = new DataInputStream(journal().openRead())) {
                transaction = in.readUTF();
                if (!CareProfiles.isPersonalId(transaction)) throw new IOException("Invalid restore journal");
                int count = count(in, MAX_FILES + MAX_PROFILES);
                for (int i = 0; i < count; i++) {
                    String owner = in.readUTF(), name = in.readUTF();
                    File target;
                    if (name.isEmpty()) {
                        target = ProfileMasks.file(context, owner);
                    } else {
                        if (!CaptureProvider.isCapture(name)) throw new IOException("Invalid restore journal file");
                        target = new File(CaptureProvider.directory(context, owner), name);
                    }
                    installs.add(new Install(owner, null, target, null));
                }
            } catch (FileNotFoundException absent) {
                return;
            }
            if (transaction.equals(profiles.lastRestore())) journal().delete();
            else rollback(installs, transaction);
        }
    }

    private void rollback(List<Install> installs, String transaction) throws IOException {
        Map<File, EarSide> ears = new HashMap<>();
        for (Install item : installs) {
            remove(item.target);
            remove(pendingFile(item.target, transaction));
            if (CaptureProvider.isCapture(item.target.getName())) ears.put(item.target, EarSide.NONE);
        }
        EarSide.restore(context, ears);
        journal().delete();
    }

    private static void remove(File file) throws IOException {
        if (file.exists() && !file.delete()) throw new IOException("Cannot roll back restore");
    }

    private static File pendingFile(File target, String transaction) {
        return new File(target.getParentFile(), "." + target.getName() + ".restore-" + transaction);
    }

    private static File conflictFile(File folder, Capture capture) {
        int extension = capture.name.lastIndexOf('.');
        String stem = capture.name.substring(0, extension).replaceFirst("-[0-9]{70,78}$", "");
        return new File(folder, stem + "-" + new BigInteger(1, capture.digest) + capture.name.substring(extension));
    }

    private static boolean sameCapture(File file, Capture capture) throws IOException {
        if (!file.isFile() || file.length() != capture.staged.length()) return false;
        MessageDigest digest = digest();
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            for (int read; (read = in.read(buffer)) != -1;) digest.update(buffer, 0, read);
        }
        return MessageDigest.isEqual(digest.digest(), capture.digest);
    }

    private static void install(File source, File target, long modified, String transaction) throws IOException {
        File parent = target.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create restore directory");
        File pending = pendingFile(target, transaction);
        try {
            try (InputStream in = new FileInputStream(source); FileOutputStream out = new FileOutputStream(pending)) {
                copy(in, out, source.length(), null);
                out.getFD().sync();
            }
            if (modified >= 0 && !pending.setLastModified(modified)) throw new IOException("Cannot restore date");
            if (target.exists() || !pending.renameTo(target)) throw new IOException("Cannot restore file");
        } finally {
            pending.delete();
        }
    }

    private static int count(DataInputStream in, int max) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > max) throw new IOException("Invalid entry count");
        return count;
    }

    private static void writeFile(DataOutputStream out, File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            long length = file.length();
            out.writeLong(length);
            copy(in, out, length, null);
            if (in.read() != -1) throw new IOException("File changed while backing up");
        }
    }

    private static byte[] readFile(DataInputStream in, File file, long maximum) throws IOException {
        long length = in.readLong();
        if (length < 0 || length > maximum || length > file.getParentFile().getUsableSpace()) {
            throw new IOException("Backup entry does not fit");
        }
        MessageDigest digest = digest();
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file))) {
            copy(in, out, length, digest);
        }
        return digest.digest();
    }

    private static void copy(InputStream in, OutputStream out, long remaining,
                             MessageDigest digest) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        while (remaining > 0) {
            int read = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (read < 0) throw new IOException("Incomplete backup entry");
            if (digest != null) digest.update(buffer, 0, read);
            out.write(buffer, 0, read);
            remaining -= read;
        }
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
