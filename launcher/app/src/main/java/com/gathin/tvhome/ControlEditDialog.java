package com.gathin.tvhome;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.Toast;

import java.util.Arrays;
import java.util.List;

/** 控制中心快捷入口编辑对话框，控制中心与设置页共用。 */
final class ControlEditDialog {
    private ControlEditDialog() { }

    static void show(Context ctx, Runnable onDone) {
        final int[] last = {-1};
        List<String> current = ControlLayout.entries(ctx);
        String[] labels = new String[ControlLayout.ALL.length];
        boolean[] checked = new boolean[ControlLayout.ALL.length];
        for (int i = 0; i < ControlLayout.ALL.length; i++) {
            labels[i] = ControlLayout.label(ControlLayout.ALL[i]);
            checked[i] = current.contains(ControlLayout.ALL[i]);
        }
        new AlertDialog.Builder(ctx)
                .setTitle(R.string.control_edit_entries)
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> {
                    last[0] = which;
                    if (!isChecked && ControlLayout.entries(ctx).size() <= 1) {
                        ((AlertDialog) dialog).getListView().setItemChecked(which, true);
                        Toast.makeText(ctx, R.string.control_edit_at_least_one, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ControlLayout.toggle(ctx, ControlLayout.ALL[which]);
                })
                .setNeutralButton(R.string.control_edit_move_up, (d, which) -> move(ctx, -1, last[0]))
                .setNegativeButton(R.string.control_edit_move_down, (d, which) -> move(ctx, 1, last[0]))
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    if (onDone != null) onDone.run();
                })
                .show();
    }

    private static void move(Context ctx, int delta, int index) {
        if (index < 0 || index >= ControlLayout.ALL.length) return;
        if (ControlLayout.move(ctx, ControlLayout.ALL[index], delta)) {
            Toast.makeText(ctx, R.string.control_edit_reordered, Toast.LENGTH_SHORT).show();
        }
    }
}
