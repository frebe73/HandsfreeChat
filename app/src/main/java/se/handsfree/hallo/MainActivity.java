package se.handsfree.hallo;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.widget.LinearLayout;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Visar vad som återstår att ställa in och öppnar rätt inställningar. */
public class MainActivity extends Activity {
    private static final int PICK_MODEL = 1;

    private Ui.Row microphone;
    private Ui.Row model;
    private Ui.Row sending;
    private Ui.Row reading;
    private boolean importing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui ui = new Ui(this);
        LinearLayout page = ui.page(R.string.setup_page_button);

        LinearLayout needed = ui.card(page, R.string.setup_needed);
        microphone = ui.row(needed, R.string.status_mic, R.string.mic_button,
                v -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 0));
        model = ui.row(needed, R.string.status_model, R.string.model_button, v -> pickModel());
        sending = ui.row(needed, R.string.status_send, R.string.accessibility_button,
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        reading = ui.row(needed, R.string.status_read, R.string.notifications_button,
                v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));

        LinearLayout headset = ui.card(page, R.string.setup_headset);
        // Samma intent som Androids Bluetooth-tjänst skickar vid knapptryck.
        ui.row(headset, R.string.setup_button, R.string.setup_button_hint,
                v -> startActivity(new Intent(Intent.ACTION_VOICE_COMMAND)));
        // Skickas av vissa headset (långtryck på medieknappen) när telefonen är låst.
        ui.row(headset, R.string.hands_free_button, R.string.setup_button_hint,
                v -> startActivity(new Intent(RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE)));
        ui.row(headset, R.string.assistant_button, R.string.assistant_hint,
                v -> startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        showStatus();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        showStatus();
    }

    private void showStatus() {
        mark(microphone, checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                R.string.mic_button);
        if (!importing) {
            mark(model, Dictation.get(this).hasModel(), R.string.model_button);
        }
        mark(sending, isListed("enabled_accessibility_services", SignalSendService.class), R.string.accessibility_button);
        mark(reading, isListed("enabled_notification_listeners", MessageReader.class), R.string.notifications_button);
    }

    private void mark(Ui.Row row, boolean ok, int action) {
        row.getSubtitle().setText(ok ? "✓ " + getString(R.string.status_ok) : "✗ " + getString(action));
        row.getSubtitle().setTextColor(getColor(ok ? R.color.ok : R.color.recording));
    }

    private boolean isListed(String setting, Class<?> service) {
        String enabled = Settings.Secure.getString(getContentResolver(), setting);
        ComponentName name = new ComponentName(this, service);
        return enabled != null && (enabled.contains(name.flattenToString()) || enabled.contains(name.flattenToShortString()));
    }

    // ---------- Import av Whisper-modell (.zip) ----------

    private void pickModel() {
        if (importing) {
            return;
        }
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip"), PICK_MODEL);
        } catch (ActivityNotFoundException e) {
            model.getSubtitle().setText(R.string.model_failed);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != PICK_MODEL || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        importing = true;
        model.getSubtitle().setText(R.string.model_importing);
        new Thread(() -> {
            File tmp = new File(getFilesDir(), "model_tmp");
            String error = null;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                deleteTree(tmp);
                unzip(in, tmp);
                Dictation.get(this).installModel(tmp);
            } catch (Exception e) {
                error = e.getMessage();
            }
            deleteTree(tmp);
            String result = error;
            runOnUiThread(() -> {
                importing = false;
                showStatus();
                if (result != null) {
                    model.getSubtitle().setText(getString(R.string.model_failed) + ": " + result);
                }
            });
        }).start();
    }

    private static void unzip(InputStream in, File dest) throws IOException {
        String root = dest.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(in))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                File out = new File(dest, entry.getName());
                if (!(out.getCanonicalPath() + File.separator).startsWith(root)) {
                    throw new IOException("Ogiltig sökväg i zip: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    out.mkdirs();
                } else {
                    out.getParentFile().mkdirs();
                    Files.copy(zip, out.toPath());
                }
            }
        }
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        file.delete();
    }
}
