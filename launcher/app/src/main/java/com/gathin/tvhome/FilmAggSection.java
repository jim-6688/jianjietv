package com.gathin.tvhome;

import android.app.Activity;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 影视源面板里的「聚合源」区块，独立窗口（{@link FilmSourcesActivity}）与抽屉页
 * （{@link FilmSourcesPanel}）共用：两边 inflate 的是同一个布局。
 *
 * <p>交互：展开成员清单多选（复选行）→「生成聚合源并切换」保存成员并切到聚合源地址；
 * 「网盘源」行是聚合筛选开关，默认自动屏蔽需要登录网盘的站点，点击即改并后台重新生成。
 * 真正的拉取、合并、托管在 {@link FilmSourceAggregator} 与 {@link ConfigServer}。
 */
final class FilmAggSection {

    private FilmAggSection() {
    }

    static void bind(Activity a, View panel) {
        View box = panel.findViewById(R.id.aggBox);
        String aggUrl = ConfigServer.aggUrl();
        if (box == null) return;
        // 没有局域网地址（常驻服务没起来）时聚合源没有托管点，整块隐藏。
        if (aggUrl == null) {
            box.setVisibility(View.GONE);
            return;
        }
        box.setVisibility(View.VISIBLE);

        TextView summary = panel.findViewById(R.id.aggSummary);
        TextView toggle = panel.findViewById(R.id.aggToggle);
        LinearLayout memberList = panel.findViewById(R.id.aggMemberList);
        TextView go = panel.findViewById(R.id.aggGo);
        TextView panRow = panel.findViewById(R.id.aggPanRow);

        Set<String> selected = new HashSet<>();
        List<String[]> candidates = new ArrayList<>();
        for (String[] source : FilmSources.all(a)) {
            if (FilmSourceAggregator.isAggUrl(source[1])) continue;   // 聚合源自己不能当成员
            candidates.add(source);
        }
        List<String[]> saved = FilmSources.aggMembers(a);
        Set<String> candidateUrls = new HashSet<>();
        for (String[] source : candidates) candidateUrls.add(source[1]);
        if (!saved.isEmpty()) {
            // 只认仍在候选里的已选成员：内置源换过地址后，旧的成员记录不能算数。
            for (String[] member : saved) {
                if (candidateUrls.contains(member[1])) selected.add(member[1]);
            }
        }
        if (selected.isEmpty()) {
            // 从没选过（或旧记录全都失效）：默认勾上两个主力单源（嗷呜、肥猫），遥控器上改起来也快。
            for (String[] source : candidates) {
                if (source[0].equals("嗷呜") || source[0].equals("肥猫")) selected.add(source[1]);
            }
        }

        refreshSummary(a, summary, selected.size());
        updatePanRow(a, panRow);

        toggle.setOnClickListener(v -> {
            boolean expand = memberList.getVisibility() != View.VISIBLE;
            memberList.setVisibility(expand ? View.VISIBLE : View.GONE);
            go.setVisibility(expand ? View.VISIBLE : View.GONE);
            toggle.setText(expand ? "收起成员清单 ▾" : "选择成员源 ▸");
            if (expand) {
                // 每次展开都重建：候选源（手机扫码新加的）可能变过
                buildMembers(a, memberList, candidates, selected, () ->
                        refreshSummary(a, summary, selected.size()));
            }
        });

        go.setOnClickListener(v -> {
            List<String[]> chosen = new ArrayList<>();
            for (String[] source : candidates) {
                if (selected.contains(source[1])) chosen.add(source);
            }
            if (chosen.isEmpty()) {
                Toast.makeText(a, "至少勾选一个成员源", Toast.LENGTH_SHORT).show();
                return;
            }
            FilmSources.setAggMembers(a, chosen);
            Toast.makeText(a, "正在生成聚合源（约十几秒）…", Toast.LENGTH_SHORT).show();
            // switchTo 检测到聚合地址会先重新生成文件再切，报告在完成 Toast 里。
            FilmSourceSwitcher.switchTo(a.getApplicationContext(), "聚合源", aggUrl, (ok, message) ->
                    Toast.makeText(a.getApplicationContext(), message, Toast.LENGTH_LONG).show());
            memberList.postDelayed(() -> {
                memberList.setVisibility(View.GONE);
                go.setVisibility(View.GONE);
                toggle.setText("选择成员源 ▸");
            }, 100);
        });

        panRow.setOnClickListener(v -> {
            boolean allow = !FilmSources.allowPan(a);
            FilmSources.setAllowPan(a, allow);
            updatePanRow(a, panRow);
            refreshSummary(a, summary, selected.size());
            // 开关改完立刻后台重新生成，下次切到聚合源就是新筛选；结果用轻提示告知。
            if (!FilmSources.aggMembers(a).isEmpty()) {
                Toast.makeText(a, allow ? "网盘源已改为保留，正在重新聚合…" : "网盘源已改为自动屏蔽，正在重新聚合…",
                        Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    FilmSourceAggregator.Report rep = FilmSourceAggregator.regenerate(a.getApplicationContext());
                    if (rep != null) {
                        a.runOnUiThread(() -> Toast.makeText(a.getApplicationContext(), rep.summary(),
                                Toast.LENGTH_LONG).show());
                    }
                }, "agg-refresh-pan").start();
            }
        });
    }

    /** 成员清单：复选行，OK/点击切换勾选；每改一项刷新状态行。 */
    private static void buildMembers(Activity a, LinearLayout list, List<String[]> candidates,
                                     Set<String> selected, Runnable onChange) {
        list.removeAllViews();
        for (String[] source : candidates) {
            TextView row = new TextView(a);
            row.setTextSize(TypedValue.COMPLEX_UNIT_PX, TvType.px(a, TvType.L3));
            row.setTextColor(TvType.PRIMARY);
            row.setBackgroundResource(R.drawable.settings_choice_bg);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(a, 14), 0, dp(a, 14), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(a, 40));
            lp.topMargin = dp(a, 6);
            row.setLayoutParams(lp);
            row.setFocusable(true);
            row.setClickable(true);
            paint(row, source[0], selected.contains(source[1]));
            row.setOnClickListener(v -> {
                if (!selected.add(source[1])) {
                    selected.remove(source[1]);   // 已勾选：取消
                }
                paint(row, source[0], selected.contains(source[1]));
                onChange.run();
            });
            list.addView(row, lp);
        }
    }

    private static void paint(TextView row, String name, boolean checked) {
        row.setText((checked ? "☑  " : "☐  ") + name);
        row.setTextColor(checked ? TvType.ACCENT : TvType.PRIMARY);
    }

    /** 状态行：成员数、网盘筛选、聚合文件是否已生成。 */
    private static void refreshSummary(Activity a, TextView summary, int memberCount) {
        boolean generated = FilmSources.aggFile(a).isFile();
        summary.setText("成员 " + memberCount + " 个 · 网盘源"
                + (FilmSources.allowPan(a) ? "保留" : "自动屏蔽")
                + " · 聚合文件" + (generated ? "已生成" : "未生成"));
    }

    private static void updatePanRow(Activity a, TextView row) {
        row.setText(FilmSources.allowPan(a)
                ? "网盘源：保留（点击改为自动屏蔽）"
                : "网盘源：自动屏蔽（点击改为保留）");
    }

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }
}
