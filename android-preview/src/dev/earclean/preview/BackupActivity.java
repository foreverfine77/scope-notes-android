package dev.earclean.preview;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

public final class BackupActivity extends android.app.Activity {
    private static final int CREATE = 1, OPEN = 2;
    private static final String STORAGE_PROVIDER = "com.android.externalstorage.documents";
    private ScopeUi style;
    private ScopeBackup backup;
    private boolean busy, restored;
    private ScopeBackup.Prepared displayedBackup;

    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(AppLanguage.apply(base));
    }

    @Override protected void onCreate(Bundle state) {
        style = new ScopeUi(this);
        style.load();
        setTheme(style.windowTheme());
        super.onCreate(state);
        restored = state != null && state.getBoolean("restored");
        if (restored) setResult(RESULT_OK);
        backup = new ScopeBackup(this);
        LinearLayout page = style.page();
        style.fit(this, page, 16, 12);
        Button back = style.iconButton("back", getString(R.string.back));
        back.setOnClickListener(view -> finish());
        page.addView(back, new LinearLayout.LayoutParams(style.dp(48), style.dp(48)));
        TextView title = style.label(getString(R.string.backup_title), 30, style.TEXT);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        style.add(page, title, 18);
        Button export = style.button(getString(R.string.backup_export));
        export.setOnClickListener(view -> pick(true));
        style.add(page, export, 24);
        Button restore = style.button(getString(R.string.backup_restore));
        restore.setOnClickListener(view -> pick(false));
        style.add(page, restore, 10);
        setContentView(page);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("restored", restored);
        super.onSaveInstanceState(state);
    }

    private void pick(boolean export) {
        if (busy) return;
        Intent picker = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        picker.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        picker.setType(export ? "application/octet-stream" : "*/*");
        if (export) {
            picker.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            String date = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
            picker.putExtra(Intent.EXTRA_TITLE, getString(R.string.app_name) + "-" + date + ScopeBackup.EXTENSION);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            String folder = getPreferences(MODE_PRIVATE).getString("backup.folder", "primary:Documents");
            picker.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                    DocumentsContract.buildDocumentUri(STORAGE_PROVIDER, folder));
        }
        try {
            startActivityForResult(picker, export ? CREATE : OPEN);
        } catch (ActivityNotFoundException error) {
            message(R.string.backup_picker_missing);
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == CREATE || requestCode == OPEN) enterPassword(data.getData(), requestCode == CREATE);
    }

    private void enterPassword(Uri uri, boolean export) {
        LinearLayout panel = column();
        if (!export) addSource(panel, uri);
        EditText password = passwordField(R.string.backup_password);
        style.add(panel, password, 6);
        EditText repeat = null;
        if (export) {
            repeat = passwordField(R.string.backup_repeat);
            style.add(panel, repeat, 6);
        }
        EditText confirmation = repeat;
        ScopeDialog dialog = new ScopeDialog.Builder(this)
                .setTitle(export ? R.string.backup_export : R.string.backup_restore)
                .setView(panel)
                .setNegativeButton(android.R.string.cancel, (d, which) -> { if (export) discard(uri); })
                .setPositiveButton(R.string.backup_continue, null).create();
        if (export) dialog.setOnCancelListener(d -> discard(uri));
        dialog.show();
        dialog.getButton(-1).setOnClickListener(view -> {
            if (password.length() < (export ? 8 : 1)) {
                password.setError(getString(export ? R.string.backup_password_short : R.string.backup_password));
                return;
            }
            char[] secret = characters(password);
            if (confirmation != null) {
                char[] again = characters(confirmation);
                boolean matches = Arrays.equals(secret, again);
                Arrays.fill(again, (char) 0);
                if (!matches) {
                    Arrays.fill(secret, (char) 0);
                    confirmation.setError(getString(R.string.backup_password_mismatch));
                    return;
                }
                confirmation.setText("");
            }
            password.setText("");
            dialog.dismiss();
            runBackup(uri, secret, export);
        });
    }

    private EditText passwordField(int hint) {
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setHint(hint);
        field.setTextColor(style.TEXT);
        field.setHintTextColor(style.MUTED);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return field;
    }

    private static char[] characters(EditText field) {
        Editable text = field.getText();
        char[] copy = new char[text.length()];
        text.getChars(0, text.length(), copy, 0);
        return copy;
    }

    private void runBackup(Uri uri, char[] secret, boolean export) {
        ScopeDialog progress = busyDialog(export ? R.string.backup_exporting : R.string.backup_reading);
        new Thread(() -> {
            ScopeBackup.Prepared prepared = null;
            boolean ok = false;
            try {
                if (export) backup.exportTo(uri, secret);
                else prepared = backup.read(uri, secret);
                ok = true;
            } catch (IOException | RuntimeException error) {
                if (export) discard(uri);
            } finally {
                Arrays.fill(secret, (char) 0);
            }
            ScopeBackup.Prepared result = prepared;
            boolean success = ok;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    if (result != null) result.close();
                    return;
                }
                endBusy(progress);
                if (!success) {
                    message(export ? R.string.backup_export_failed : R.string.backup_read_failed);
                } else {
                    rememberFolder(uri);
                    if (export) message(R.string.backup_export_done);
                    else confirmRestore(uri, result);
                }
            });
        }, "scope-backup-read").start();
    }

    private void confirmRestore(Uri uri, ScopeBackup.Prepared result) {
        LinearLayout panel = column();
        addSource(panel, uri);
        style.add(panel, style.label(getString(R.string.backup_counts, result.profileCount(),
                result.photos, result.videos), 14, style.TEXT), 12);
        displayedBackup = result;
        ScopeDialog dialog = new ScopeDialog.Builder(this).setTitle(R.string.backup_restore)
                .setView(panel)
                .setNegativeButton(android.R.string.cancel, (d, which) -> discardPreview())
                .setPositiveButton(R.string.backup_restore, (d, which) -> {
                    displayedBackup = null;
                    restore(result);
                }).create();
        dialog.setOnCancelListener(d -> discardPreview());
        dialog.show();
    }

    @Override protected void onDestroy() {
        discardPreview();
        super.onDestroy();
    }

    private void discardPreview() {
        if (displayedBackup == null) return;
        displayedBackup.close();
        displayedBackup = null;
    }

    private void restore(ScopeBackup.Prepared result) {
        ScopeDialog progress = busyDialog(R.string.backup_restoring);
        new Thread(() -> {
            boolean success = false;
            try (ScopeBackup.Prepared prepared = result) {
                backup.restore(prepared);
                success = true;
            } catch (IOException | RuntimeException error) {
                // The restore journal protects the existing library.
            }
            boolean complete = success;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                endBusy(progress);
                if (complete) {
                    restored = true;
                    setResult(RESULT_OK);
                }
                message(complete ? R.string.backup_restore_done : R.string.backup_restore_failed);
            });
        }, "scope-backup-restore").start();
    }

    private ScopeDialog busyDialog(int title) {
        busy = true;
        ScopeDialog progress = new ScopeDialog.Builder(this).setTitle(title).create();
        progress.setCancelable(false);
        progress.show();
        return progress;
    }

    private void endBusy(ScopeDialog progress) {
        progress.dismiss();
        busy = false;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private void addSource(LinearLayout panel, Uri uri) {
        String filename = null;
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) filename = cursor.getString(0);
        } catch (RuntimeException ignored) {
            // The document URI still identifies sources that omit a display name.
        }
        if (!TextUtils.isEmpty(filename)) style.add(panel, style.label(filename, 15, style.TEXT), 6);
        String id = storageDocumentId(uri);
        String path = id == null ? uri.toString()
                : id.startsWith("primary:") ? getString(R.string.backup_internal) + "/" + id.substring(8) : id;
        TextView source = style.label(path, 12, style.MUTED);
        source.setTextIsSelectable(true);
        style.add(panel, source, 4);
    }

    private String storageDocumentId(Uri uri) {
        if (!STORAGE_PROVIDER.equals(uri.getAuthority())) return null;
        try {
            return DocumentsContract.getDocumentId(uri);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private void rememberFolder(Uri uri) {
        String id = storageDocumentId(uri);
        if (id == null) return;
        int slash = id.lastIndexOf('/');
        int colon = id.indexOf(':');
        if (colon >= 0) {
            String folder = slash > colon ? id.substring(0, slash) : id.substring(0, colon + 1);
            getPreferences(MODE_PRIVATE).edit().putString("backup.folder", folder).apply();
        }
    }

    private void discard(Uri uri) {
        try {
            DocumentsContract.deleteDocument(getContentResolver(), uri);
        } catch (IOException | RuntimeException ignored) {
            // A provider may not let an app remove an incomplete document.
        }
    }

    private void message(int text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
