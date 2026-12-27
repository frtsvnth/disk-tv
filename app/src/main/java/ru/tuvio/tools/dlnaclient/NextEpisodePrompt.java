package ru.tuvio.tools.dlnaclient;

import android.app.Activity;
import android.app.Dialog;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.Window;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Owned by a single visible playback session. Closing the dialog always cancels the timer. */
final class NextEpisodePrompt implements Runnable {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Dialog dialog;
    private final TextView label;
    private final ProgressBar progress;
    private final View cancel;
    private final Runnable play;
    private final long deadline;
    private int seconds;

    NextEpisodePrompt(Activity owner, String title, Runnable play, Runnable onDismiss) {
        this.play = play;
        dialog = new Dialog(owner);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_episode);
        label = dialog.findViewById(R.id.nextCountdown);
        progress = dialog.findViewById(R.id.nextProgress);
        ((TextView) dialog.findViewById(R.id.nextTitle)).setText(title);
        View start = dialog.findViewById(R.id.playNext);
        cancel = dialog.findViewById(R.id.cancelNext);
        start.setOnClickListener(v -> advance());
        cancel.setOnClickListener(v -> dismiss());
        dialog.setOnDismissListener(d -> {
            main.removeCallbacks(this);
            onDismiss.run();
        });
        Ui.showDialog(owner, dialog);
        start.requestFocus();
        deadline = SystemClock.uptimeMillis() + progress.getMax();
        run();
    }

    @Override public void run() {
        if (!dialog.isShowing()) return;
        int left = (int) (deadline - SystemClock.uptimeMillis());
        if (left <= 0) {
            if (cancel.isFocused()) dismiss();
            else advance();
            return;
        }
        progress.setProgress(left);
        int value = (left + 999) / 1000;
        if (value != seconds) {
            seconds = value;
            label.setText(label.getContext().getString(R.string.next_countdown, value));
        }
        main.postDelayed(this, Math.min(80, left));
    }

    private void advance() {
        if (!dialog.isShowing()) return;
        dismiss();
        play.run();
    }

    void dismiss() {
        main.removeCallbacks(this);
        dialog.dismiss();
    }
}
