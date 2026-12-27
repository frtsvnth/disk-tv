package ru.tuvio.tools.dlnaclient;

import android.app.Activity;
import android.app.Dialog;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;

import java.util.function.Consumer;

final class FolderDialogs {
    private FolderDialogs() {}

    static void search(Activity owner, String query, Consumer<String> apply) {
        Dialog dialog = new Dialog(owner);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_folder_search);
        EditText input = dialog.findViewById(R.id.folderQuery);
        input.setText(query);
        input.setSelection(query.length());
        View submit = dialog.findViewById(R.id.applySearch);
        submit.setOnClickListener(v -> {
            dialog.dismiss();
            apply.accept(input.getText().toString().trim());
        });
        input.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) submit.performClick();
                return true;
            }
            return false;
        });
        View clear = dialog.findViewById(R.id.clearSearch);
        clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        clear.setOnClickListener(v -> {
            dialog.dismiss();
            apply.accept("");
        });
        input.requestFocus();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        Ui.showDialog(owner, dialog);
    }

    static void sort(Activity owner, SortPreferences order, Runnable apply) {
        Dialog dialog = new Dialog(owner);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_folder_sort);
        RadioGroup fields = dialog.findViewById(R.id.fieldOptions);
        String[] names = owner.getResources().getStringArray(R.array.settings_sort_fields);
        for (int i = 0; i < fields.getChildCount(); i++) {
            ((RadioButton) fields.getChildAt(i)).setText(names[i]);
        }
        View selected = fields.getChildAt(order.field());
        fields.check(selected.getId());
        RadioButton descending = dialog.findViewById(R.id.descending);
        RadioButton ascending = dialog.findViewById(R.id.ascending);
        (order.descending() ? descending : ascending).setChecked(true);
        CheckBox folders = dialog.findViewById(R.id.foldersFirst);
        folders.setChecked(order.foldersFirst());
        dialog.findViewById(R.id.applySort).setOnClickListener(v -> {
            int field = fields.indexOfChild(fields.findViewById(fields.getCheckedRadioButtonId()));
            order.field(field);
            order.descending(descending.isChecked());
            order.foldersFirst(folders.isChecked());
            dialog.dismiss();
            apply.run();
        });
        Ui.showDialog(owner, dialog);
        selected.requestFocus();
    }
}
