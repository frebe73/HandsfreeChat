package se.handsfree.hallo;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
// import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Appens startsida. Mikrofonknappen eller headsetknappen startar inspelningen: spelar in vad du säger, gör om det till text och skickar
 * texten till en Signal-grupp. Det går att prata med låst telefon, men den måste låsas
 * upp innan texten skickas, eftersom Signal inte kan visas ovanpå låsskärmen.
 * Är ChatGPT eller Claude vald öppnas i stället den appens eget röstläge.
 *
 * Byt inte namn på klassen eller paketet: då glömmer Android att användaren
 * har valt appen som standard för headsetknappen.
 */
public class HalloActivity extends Activity implements Dictation.Listener {
    static final String SIGNAL_PACKAGE = "org.thoughtcrime.securesms";

    /* ChatGPT är avstängt.
    private static final String CHATGPT_PACKAGE = "com.openai.chatgpt";
    private static final Uri CHATGPT_VOICE = Uri.parse("https://chatgpt.com/voice");
    */

    private enum State {IDLE, STARTING, LISTENING, TRANSCRIBING, UNSENT}

    private Dictation dictation;
    private TextView status;
    private TextView recipient;
    private ImageButton mic;
    private View pulse;
    private ListView history;
    private HistoryAdapter historyAdapter;
    private String shownChat;
    private final Runnable onHistoryChange = this::showHistory;
    private ObjectAnimator pulsing;

    private State state = State.IDLE;
    /** Ett tryck på headsetknappen som ännu inte har hanterats. */
    private boolean pending;
    /** Inspelningen startades med mikrofonknappen, så stanna kvar på sidan om inget hörs. */
    private boolean manual;
    /** Text som väntar på att telefonen låses upp. */
    private String unsent;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dictation = Dictation.get(this);
        setContentView(R.layout.activity_hallo);
        status = findViewById(R.id.status);
        recipient = findViewById(R.id.recipient);
        mic = findViewById(R.id.mic);
        pulse = findViewById(R.id.pulse);
        // Chattnamnen ska inte gå att läsa på en låst telefon.
        recipient.setOnClickListener(v -> {
            if (Target.current(this) == Target.SIGNAL) {
                whenUnlocked(this::chooseRecipient);
            } else {
                openSettings();
            }
        });
        history = findViewById(R.id.history);
        historyAdapter = new HistoryAdapter(this);
        history.setAdapter(historyAdapter);
        History.get(this).setOnChange(onHistoryChange);
        mic.setOnClickListener(v -> onMic());
        findViewById(R.id.settings).setOnClickListener(v -> openSettings());
        findViewById(R.id.content).setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        arrange(getResources().getConfiguration());
        pulsing = ObjectAnimator.ofPropertyValuesHolder(pulse,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.6f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.6f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.5f, 0f));
        pulsing.setDuration(1400);
        pulsing.setRepeatCount(ValueAnimator.INFINITE);
        show(State.IDLE, getString(R.string.tap_to_talk));
        pending = !openedManually(getIntent());
    }

    /** Vrids telefonen byts bara layouten, så att en pågående inspelning inte avbryts. */
    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        arrange(config);
    }

    /** Stående: historiken ovanför mikrofonen. Liggande: historiken till vänster om den. */
    private void arrange(Configuration config) {
        boolean landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout body = findViewById(R.id.body);
        body.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);

        View frame = findViewById(R.id.history_frame);
        LinearLayout.LayoutParams frameParams = landscape
                ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        frameParams.topMargin = ((LinearLayout.LayoutParams) frame.getLayoutParams()).topMargin; // plats för rubriken
        frame.setLayoutParams(frameParams);

        LinearLayout panel = findViewById(R.id.panel);
        panel.setLayoutParams(landscape
                ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        panel.setGravity(landscape ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL);
        status.setMaxLines(landscape ? 3 : 6);
        ((ImageView) findViewById(R.id.background)).setImageResource(R.drawable.bg_waves);
    }

    /** Från appikonen, till skillnad från headsetknappen och telefonens assistentgest. */
    private static boolean openedManually(Intent intent) {
        return Intent.ACTION_MAIN.equals(intent.getAction());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (openedManually(intent)) {
            return;
        }
        if (dictation.isRecording()) {
            dictation.stop(); // andra trycket = jag har pratat klart
        } else {
            pending = true;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        showRecipient();
        if (pending) {
            pending = false;
            listen(false);
        }
    }

    /** Fokus ändras när låsskärmen kommer eller försvinner. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        showHistory();
    }

    /** Startsidan syns ovanpå låsskärmen, men meddelandena ska inte gå att läsa där. */
    private void showHistory() {
        SignalGroup group = Target.current(this) == Target.SIGNAL ? SignalGroup.current(this) : null;
        String chat = group == null ? "" : group.getId();
        List<History.Message> messages = getSystemService(KeyguardManager.class).isKeyguardLocked()
                ? List.of() : History.get(this).messages(chat);
        historyAdapter.show(messages);
        if (!chat.equals(shownChat) && !messages.isEmpty()) {
            shownChat = chat;
            history.setSelection(messages.size() - 1);
        }
    }

    @Override
    protected void onDestroy() {
        if (History.get(this).getOnChange() == onHistoryChange) { // en ny sida kan redan ha tagit över
            History.get(this).setOnChange(null);
        }
        pulsing.cancel();
        dictation.cancel(this);
        super.onDestroy();
    }

    private void showRecipient() {
        Target target = Target.current(this);
        if (state == State.IDLE) {
            show(State.IDLE, idleText());
        }
        if (target != Target.SIGNAL) {
            recipient.setText(getString(R.string.recipient, target.label));
            recipient.setContentDescription(getString(R.string.recipient_app_description, target.label));
            showHistory();
            return;
        }
        SignalGroup group = SignalGroup.current(this);
        recipient.setText(group == null ? getString(R.string.choose_chat) : getString(R.string.recipient_signal, group.getName()));
        recipient.setContentDescription(group == null
                ? getString(R.string.choose_chat) : getString(R.string.recipient_description, group.getName()));
        showHistory();
    }

    private void chooseRecipient() {
        SignalGroup chosen = SignalGroup.current(this);
        PopupMenu popup = new PopupMenu(this, recipient, Gravity.CENTER_HORIZONTAL);
        Menu menu = popup.getMenu();
        for (SignalGroup group : SignalGroup.available(this)) {
            menu.add(1, Menu.NONE, Menu.NONE, group.getName())
                    .setChecked(chosen != null && group.getId().equals(chosen.getId()))
                    .setOnMenuItemClickListener(item -> {
                        SignalGroup.select(this, group);
                        if (state == State.IDLE) {
                            show(State.IDLE, getString(R.string.tap_to_talk));
                        }
                        showRecipient();
                        return true;
                    });
        }
        menu.setGroupCheckable(1, true, true);
        if (!SignalGroup.canListChats(this)) {
            menu.add(R.string.more_chats).setOnMenuItemClickListener(item -> {
                startActivity(new Intent(this, MainActivity.class));
                return true;
            });
        }
        popup.show();
    }

    private void onMic() {
        switch (state) {
            case IDLE -> listen(true);
            case LISTENING -> dictation.stop();
            case UNSENT -> unlockAndSend();
            default -> { }
        }
    }

    /** Avbryter utan att skicka något. */
    private void openSettings() {
        dictation.cancel(this);
        unsent = null;
        show(State.IDLE, getString(R.string.tap_to_talk));
        whenUnlocked(() -> startActivity(new Intent(this, SettingsActivity.class)));
    }

    private void show(State newState, String message) {
        state = newState;
        status.setText(message);
        boolean listening = newState == State.LISTENING;
        boolean busy = newState == State.STARTING || newState == State.TRANSCRIBING;
        mic.setEnabled(!busy);
        mic.setImageResource(listening ? R.drawable.ic_stop
                : newState == State.UNSENT ? R.drawable.ic_send : R.drawable.ic_mic);
        mic.setContentDescription(getString(listening ? R.string.mic_stop
                : newState == State.UNSENT ? R.string.mic_send : R.string.mic_talk));
        mic.setBackgroundTintList(getColorStateList(
                listening ? R.color.recording : busy ? R.color.busy : R.color.accent));
        if (listening) {
            pulsing.start();
        } else {
            pulsing.cancel();
            pulse.setAlpha(0f);
        }
        // Släcks skärmen medan du pratar stänger Android av mikrofonen.
        if (listening || busy) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private String idleText() {
        Target target = Target.current(this);
        return target == Target.SIGNAL ? getString(R.string.tap_to_talk) : getString(R.string.tap_to_open, target.label);
    }

    /** Öppnar appens eget röstläge. Den appen sköter både lyssnandet och svaret och lämnas öppen. */
    private void openVoiceApp(Target target) {
        if (target.openVoice(this)) {
            finish();
        } else {
            Cues.play(this, Cues.Cue.ERROR);
            show(State.IDLE, getString(R.string.app_missing, target.label));
        }
    }

    private void listen(boolean fromButton) {
        Target target = Target.current(this);
        if (target != Target.SIGNAL) {
            whenUnlocked(() -> openVoiceApp(target));
            return;
        }
        manual = fromButton;
        unsent = null;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                || !dictation.hasModel()) {
            show(State.IDLE, getString(R.string.setup_missing));
            whenUnlocked(() -> startActivity(new Intent(this, MainActivity.class)));
            return;
        }
        if (SignalGroup.current(this) == null) {
            Cues.play(this, Cues.Cue.ERROR);
            show(State.IDLE, getString(R.string.choose_chat_first));
            return;
        }
        if (dictation.start(this)) {
            show(State.STARTING, getString(R.string.starting));
        } else {
            show(State.IDLE, getString(R.string.tap_to_talk)); // en avbruten inspelning håller på att stängas
        }
    }

    @Override
    public void onListening() {
        show(State.LISTENING, getString(R.string.listening));
    }

    @Override
    public void onTranscribing() {
        show(State.TRANSCRIBING, getString(R.string.transcribing));
    }

    @Override
    public void onResult(String result) {
        if (result != null) {
            unsent = result;
            unlockAndSend();
            // launchChatGpt();
        } else if (manual) {
            show(State.IDLE, getString(R.string.nothing_heard));
        } else {
            Toast.makeText(this, R.string.nothing_heard, Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    public void onError(String message) {
        Cues.play(this, Cues.Cue.ERROR);
        show(State.IDLE, message);
    }

    private void unlockAndSend() {
        // Avbryts upplåsningen ligger texten kvar; tryck på knappen för att försöka igen.
        show(State.UNSENT, unsent);
        whenUnlocked(this::sendSignalMessage);
    }

    /** Andra skärmar kan inte visas ovanpå låsskärmen, så be om upplåsning först om det behövs. */
    private void whenUnlocked(Runnable action) {
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        if (!keyguard.isKeyguardLocked()) {
            action.run();
            return;
        }
        keyguard.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override
            public void onDismissSucceeded() {
                action.run();
            }
        });
    }

    private void sendSignalMessage() {
        if (unsent == null) {
            return;
        }
        String message = unsent;
        SignalGroup group = SignalGroup.current(this);
        Intent share = new Intent(Intent.ACTION_SEND)
                .setClassName(SIGNAL_PACKAGE, SIGNAL_PACKAGE + ".sharing.v2.ShareActivity")
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, message)
                .putExtra(Intent.EXTRA_SHORTCUT_ID, group.getId())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(share);
        } catch (ActivityNotFoundException e) {
            show(State.UNSENT, getString(R.string.signal_missing));
            return;
        }
        unsent = null;
        if (!SignalSendService.sendWhenReady(group, message)) {
            Toast.makeText(this, R.string.service_off, Toast.LENGTH_LONG).show();
        }
        finish();
    }

    /* ChatGPT är avstängt. Ta bort kommentaren för att starta röstläget igen.
    private void launchChatGpt() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, CHATGPT_VOICE)
                    .setPackage(CHATGPT_PACKAGE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        } catch (ActivityNotFoundException e) {
            text.setText(R.string.chatgpt_missing);
        }
    }
    */
}
