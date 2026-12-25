package se.handsfree.hallo;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

/**
 * Trycker på Signals skicka-knapp, eftersom Signal saknar API för att skicka.
 * Gör bara något en kort stund efter ett tryck på headsetknappen, och bara om
 * rätt grupp är öppen och textfältet innehåller exakt rätt meddelande.
 */
public class SignalSendService extends AccessibilityService {
    private static final long TIMEOUT_MS = 15_000;
    private static final long POLL_MS = 250;
    private static final long LEAVE_SIGNAL_MS = 1_500;
    private static final String ID = HalloActivity.SIGNAL_PACKAGE + ":id/";

    private static SignalSendService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long deadline;
    private SignalGroup group;
    private String message;

    /** Skickar när Signal visar rätt utkast. Returnerar false om tjänsten är avstängd. */
    static boolean sendWhenReady(SignalGroup group, String message) {
        if (instance == null) {
            return false;
        }
        instance.group = group;
        instance.message = message;
        instance.deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        instance.handler.removeCallbacksAndMessages(null);
        instance.handler.postDelayed(instance::poll, POLL_MS);
        return true;
    }

    private void poll() {
        if (trySend()) {
            History.get(this).addSent(group.getId(), message);
            Cues.play(this, Cues.Cue.SENT);
            // Signal visar inga notiser för en öppen chatt, och då skulle svaren inte läsas upp.
            handler.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_HOME), LEAVE_SIGNAL_MS);
            return;
        }
        if (SystemClock.elapsedRealtime() < deadline) {
            handler.postDelayed(this::poll, POLL_MS);
        } else {
            Cues.play(this, Cues.Cue.ERROR);
            Toast.makeText(this, R.string.send_failed, Toast.LENGTH_LONG).show();
        }
    }

    private boolean trySend() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !HalloActivity.SIGNAL_PACKAGE.contentEquals(
                root.getPackageName() == null ? "" : root.getPackageName())) {
            return false;
        }
        if (!hasText(root, "title", group.getName())
                || !hasText(root, "embedded_text_editor", message)) {
            return false;
        }
        AccessibilityNodeInfo send = find(root, "send_button");
        return send != null && send.isEnabled()
                && send.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    private static boolean hasText(AccessibilityNodeInfo root, String id, String expected) {
        AccessibilityNodeInfo node = find(root, id);
        return node != null && node.getText() != null
                && expected.contentEquals(node.getText().toString().trim());
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo root, String id) {
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(ID + id)) {
            if (node.isVisibleToUser()) {
                return node;
            }
        }
        return null;
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
