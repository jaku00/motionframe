package fi.zukovits.kuvakehys;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.renderscript.Allocation;
import android.renderscript.Element;
import android.renderscript.RenderScript;
import android.renderscript.ScriptIntrinsicBlur;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Settings in an iPadOS 26 style: sidebar, glass cards, switches and a blurred photo in the background. */
public class SettingsActivity extends Activity {
    private Prefs prefs;
    private final Handler h = new Handler();
    private LinearLayout sidebarList, detail;
    private ScrollView detailScroll;
    private String current = "general";
    private final List<Runnable> live = new ArrayList<>();   // live status rows
    private String startUrl;
    private boolean infoDirty = false, updateDirty = false;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        L.apply(this);
        startUrl = prefs.shareUrl();
        State.lastMotion = SystemClock.elapsedRealtime();

        FrameLayout root = new FrameLayout(this);
        ImageView bg = new ImageView(this);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap blurred = blur(State.lastShown);
        if (blurred != null) bg.setImageBitmap(blurred);
        else bg.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFFDCE6FA, 0xFFF4E8F1, 0xFFE3F1EA}));
        root.addView(bg, new FrameLayout.LayoutParams(-1, -1));
        View veil = new View(this);
        veil.setBackgroundColor(blurred != null ? 0x8CF2F2F7 : 0x33FFFFFF);
        root.addView(veil, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setPadding(dp(20), dp(20), dp(20), 0);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));

        // Sidebar
        LinearLayout sidebar = new LinearLayout(this);
        sidebar.setOrientation(LinearLayout.VERTICAL);
        sidebar.setBackground(Ui.lightGlass(this, 34));
        sidebar.setElevation(dp(3));
        sidebar.setPadding(dp(12), dp(18), dp(12), dp(12));
        TextView title = label(getString(R.string.settings), 34, Ui.BOLD, Ui.LABEL);
        title.setPadding(dp(12), dp(6), 0, dp(16));
        sidebar.addView(title);
        sidebarList = new LinearLayout(this);
        sidebarList.setOrientation(LinearLayout.VERTICAL);
        ScrollView ss = new ScrollView(this);
        ss.addView(sidebarList);
        sidebar.addView(ss);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(320), -1);
        sp.bottomMargin = dp(20);
        content.addView(sidebar, sp);

        // Content
        detailScroll = new ScrollView(this);
        detailScroll.setVerticalScrollBarEnabled(false);
        detailScroll.setClipToPadding(false);
        detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setPadding(dp(28), 0, dp(8), dp(40));
        detailScroll.addView(detail);
        content.addView(detailScroll, new LinearLayout.LayoutParams(0, -1, 1));

        setContentView(root);
        buildSidebar();
        showSection(current);
    }

    @Override protected void onResume() {
        super.onResume();
        hideSystemUi();
        h.post(tick);
    }

    @Override protected void onPause() {
        h.removeCallbacks(tick);
        if (!startUrl.equals(prefs.shareUrl())) { startUrl = prefs.shareUrl(); ImmichSync.syncNow(this); }
        if (infoDirty) { infoDirty = false; startService(new Intent(this, MotionService.class).setAction("refreshInfo")); }
        if (updateDirty) { updateDirty = false; startService(new Intent(this, MotionService.class).setAction("checkUpdate")); }
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean f) { if (f) hideSystemUi(); }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            State.lastMotion = SystemClock.elapsedRealtime();   // no standby while in settings
            for (Runnable r : live) r.run();
            h.postDelayed(this, 400);
        }
    };

    // ---------------- Sidebar ----------------

    private void buildSidebar() {
        sidebarList.removeAllViews();
        for (final Prefs.Section s : Prefs.SECTIONS) {
            boolean sel = s.id.equals(current);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(12), dp(9));
            if (sel) row.setBackground(Ui.round(Prefs.BLUE, dp(14), 0, 0));
            row.addView(new IosViews.Icon(this, s.id, s.color), new LinearLayout.LayoutParams(dp(30), dp(30)));
            TextView t = label(L.str(this, s.title()), 17, sel ? Ui.MEDIUM : Ui.REGULAR, sel ? Color.WHITE : Ui.LABEL);
            t.setPadding(dp(12), 0, 0, 0);
            row.addView(t);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { current = s.id; buildSidebar(); showSection(s.id); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(3);
            sidebarList.addView(row, lp);
        }
    }

    private TextView icon(String glyph, int color, int sizeDp) {
        TextView ic = new TextView(this);
        ic.setText(glyph);
        ic.setTextColor(Color.WHITE);
        ic.setTextSize(sizeDp * 0.5f);
        ic.setGravity(Gravity.CENTER);
        ic.setIncludeFontPadding(false);
        ic.setBackground(Ui.round(color, dp(sizeDp * 0.27f), 0, 0));
        return ic;
    }

    // ---------------- Section ----------------

    private void showSection(String id) {
        live.clear();
        detail.removeAllViews();
        Prefs.Section sec = null;
        for (Prefs.Section s : Prefs.SECTIONS) if (s.id.equals(id)) sec = s;
        if (sec == null) return;

        // Title row + Done button
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), dp(10), 0, dp(6));
        TextView t = label(L.str(this, sec.title()), 34, Ui.BOLD, Ui.LABEL);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView done = label(getString(R.string.done), 17, Ui.MEDIUM, Prefs.BLUE);
        done.setPadding(dp(22), dp(11), dp(22), dp(11));
        done.setBackground(Ui.lightGlass(this, 22));
        done.setElevation(dp(3));
        done.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finish(); } });
        head.addView(done);
        detail.addView(head);

        if (id.equals("general")) statusCard();
        if (id.equals("motion")) motionCard();
        if (id.equals("home")) homeInfo();
        if (id.equals("system")) systemCards();
        if (id.equals("updates")) updateCards();
        if (id.equals("themes")) themeCards();

        for (Prefs.Group g : sec.groups) {
            LinearLayout card = group(res(g.header), res(g.footer));
            boolean first = true;
            for (Prefs.Def d : g.defs) {
                if (!first) separator(card);
                first = false;
                card.addView(defRow(d));
            }
        }
        detailScroll.scrollTo(0, 0);
    }

    /** Group header + glass card + footer. Returns the card. */
    private LinearLayout group(String header, String footer) {
        if (header != null) {
            TextView hd = label(header.toUpperCase(Locale.getDefault()), 13, Ui.REGULAR, 0xFF6D6D72);
            hd.setPadding(dp(20), dp(22), 0, dp(7));
            detail.addView(hd);
        } else {
            View sp = new View(this);
            detail.addView(sp, new LinearLayout.LayoutParams(1, dp(22)));
        }
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.lightGlass(this, 26));
        card.setElevation(dp(1.5f));
        detail.addView(card, new LinearLayout.LayoutParams(-1, -2));
        if (footer != null) {
            TextView ft = label(footer, 13, Ui.REGULAR, 0xFF6D6D72);
            ft.setPadding(dp(20), dp(7), dp(20), 0);
            ft.setLineSpacing(0, 1.15f);
            detail.addView(ft);
        }
        return card;
    }

    private void separator(LinearLayout card) {
        View v = new View(this);
        v.setBackgroundColor(Ui.SEPARATOR);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.5f)));
        lp.leftMargin = dp(20);
        card.addView(v, lp);
    }

    private LinearLayout baseRow(String title, String subtitle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setPadding(dp(20), dp(8), dp(14), dp(8));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label(title, 17, Ui.REGULAR, Ui.LABEL));
        if (subtitle != null) texts.addView(label(subtitle, 13, Ui.REGULAR, Ui.SECONDARY));
        row.addView(texts, new LinearLayout.LayoutParams(-2, -2));
        View spacer = new View(this);
        row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        return row;
    }

    /** Resolves a string resource name; null or a missing resource gives null (no header, footer or subtitle). */
    private String res(String name) {
        String v = L.str(this, name);
        return v.isEmpty() ? null : v;
    }

    /** iOS-style segmented control for a CHOICE setting; a list for long choices (country). */
    private View choiceRow(final Prefs.Def d) {
        LinearLayout row = baseRow(L.str(this, d.title()), res(d.subtitle()));
        if (d.choices.length > 4) {
            String cur = prefs.s(d.key);
            String shown = L.choice(this, d.key, cur);
            if (d.key.equals("country") && cur.equals("auto")) {
                String cc = Holidays.country(prefs);
                if (!cc.isEmpty()) shown += " (" + L.choice(this, "country", cc) + ")";
            }
            TextView v = label(shown + "  \u203A", 17, Ui.REGULAR, Ui.SECONDARY);
            row.addView(v);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { pickChoice(d); } });
            return row;
        }
        LinearLayout seg = new LinearLayout(this);
        seg.setBackground(Ui.round(Ui.FILL, dp(9), 0, 0));
        seg.setPadding(dp(2), dp(2), dp(2), dp(2));
        String cur = prefs.s(d.key);
        for (final String opt : d.choices) {
            TextView b = label(L.choice(this, d.key, opt), 14, opt.equals(cur) ? Ui.MEDIUM : Ui.REGULAR, Ui.LABEL);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(14), dp(6), dp(14), dp(6));
            if (opt.equals(cur)) { b.setBackground(Ui.round(Color.WHITE, dp(7), 0, 0)); b.setElevation(dp(1)); }
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                prefs.put(d.key, opt);
                sideEffects(d.key);
                if (d.key.equals("language")) recreate(); else showSection(current);
            } });
            seg.addView(b);
        }
        row.addView(seg);
        return row;
    }

    private View defRow(final Prefs.Def d) {
        switch (d.type) {
            case CHOICE: return choiceRow(d);
            case BOOL: {
                LinearLayout row = baseRow(L.str(this, d.title()), res(d.subtitle()));
                IosViews.Switch sw = new IosViews.Switch(this, prefs.b(d.key));
                sw.setListener(new IosViews.OnChange<Boolean>() { public void changed(Boolean v) { prefs.put(d.key, v); sideEffects(d.key); } });
                row.addView(sw);
                return row;
            }
            case INT: {
                LinearLayout row = baseRow(L.str(this, d.title()), res(d.subtitle()));
                final TextView val = label(fmt(d, prefs.i(d.key)), 17, Ui.REGULAR, Ui.SECONDARY);
                val.setPadding(0, 0, dp(14), 0);
                row.addView(val);
                row.addView(stepper(d, val));
                return row;
            }
            case SLIDER: {
                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(0, dp(6), 0, dp(8));
                LinearLayout top = baseRow(L.str(this, d.title()), res(d.subtitle()));
                top.setMinimumHeight(dp(40));
                final TextView val = label(prefs.i(d.key) + " / " + d.max, 17, Ui.REGULAR, Ui.SECONDARY);
                top.addView(val);
                col.addView(top);
                IosViews.Slider sl = new IosViews.Slider(this, d.min, d.max, prefs.i(d.key));
                sl.setListener(new IosViews.OnChange<Integer>() { public void changed(Integer v) { prefs.put(d.key, v); val.setText(v + " / " + d.max); } });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(dp(8), 0, dp(8), 0);
                col.addView(sl, lp);
                return col;
            }
            default: {
                LinearLayout row = baseRow(L.str(this, d.title()), res(d.subtitle()));
                row.removeViewAt(1);   // remove the spacer, the text field fills the row
                final EditText et = new EditText(this);
                et.setBackground(null);
                et.setSingleLine(true);
                et.setText(prefs.s(d.key));
                et.setTextSize(17);
                et.setTypeface(Ui.REGULAR);
                et.setTextColor(0xFF3C3C43);
                et.setHintTextColor(Ui.TERTIARY);
                et.setHint(L.str(this, "hint_" + (d.key.equals("haWebhook") ? "webhook" : d.key.equals("calendarUrl") ? "calendar"
                        : d.key.equals("updateUrl") ? "update" : d.key.equals("shareUrl") ? "share" : "none")));
                et.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
                et.setEllipsize(TextUtils.TruncateAt.START);
                et.setPadding(dp(16), 0, dp(6), 0);
                et.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
                et.setInputType(d.type == Prefs.Type.DECIMAL
                        ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED
                        : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
                et.addTextChangedListener(new TextWatcher() {
                    public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                    public void onTextChanged(CharSequence s, int a, int b, int c) {}
                    public void afterTextChanged(Editable s) { prefs.put(d.key, s.toString().trim()); sideEffects(d.key); }
                });
                row.addView(et, new LinearLayout.LayoutParams(0, -2, 1));
                return row;
            }
        }
    }

    private String fmt(Prefs.Def d, int v) {
        if (Prefs.UNIT_HOUR.equals(d.unit)) return getString(R.string.fmt_hour, v);
        if (Prefs.UNIT_DAYS.equals(d.unit)) return v + " " + getString(R.string.unit_days);
        return d.unit == null ? String.valueOf(v) : v + " " + d.unit;
    }

    /** iOS stepper (− | +), long press repeats. */
    private View stepper(final Prefs.Def d, final TextView val) {
        LinearLayout st = new LinearLayout(this);
        st.setBackground(Ui.round(Ui.FILL, dp(9), 0, 0));
        st.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < 2; i++) {
            final int dir = i == 0 ? -1 : 1;
            final TextView b = label(i == 0 ? "−" : "+", 22, Ui.LIGHT, Ui.LABEL);
            b.setGravity(Gravity.CENTER);
            final Runnable step = new Runnable() {
                public void run() {
                    int stepSize = d.step;
                    int cur = prefs.i(d.key);
                    if (d.max - d.min > 100 && cur >= 60 && stepSize < 5) stepSize = 5;
                    int nv = Math.max(d.min, Math.min(d.max, cur + dir * stepSize));
                    if (d.key.startsWith("night")) nv = ((cur + dir) % 24 + 24) % 24;
                    prefs.put(d.key, nv);
                    val.setText(fmt(d, nv));
                    sideEffects(d.key);
                }
            };
            final Runnable repeat = new Runnable() { public void run() { step.run(); h.postDelayed(this, 90); } };
            b.setOnTouchListener(new View.OnTouchListener() {
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getAction()) {
                        case MotionEvent.ACTION_DOWN: b.setAlpha(0.35f); step.run(); h.postDelayed(repeat, 450); break;
                        case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: b.setAlpha(1f); h.removeCallbacks(repeat); break;
                    }
                    return true;
                }
            });
            st.addView(b, new LinearLayout.LayoutParams(dp(47), dp(32)));
            if (i == 0) {
                View sep = new View(this);
                sep.setBackgroundColor(Ui.SEPARATOR);
                st.addView(sep, new LinearLayout.LayoutParams(Math.max(1, dp(0.5f)), dp(18)));
            }
        }
        return st;
    }

    private void sideEffects(String key) {
        switch (key) {
            case "cameraFront": startService(new Intent(this, MotionService.class).setAction("restartCamera")); break;
            case "weather": case "lat": case "lon": case "placeName": case "calendarUrl":
            case "webRemote": case "webPort": case "haEnabled": infoDirty = true; break;
            case "updateUrl": case "updateHours": case "deviceName": updateDirty = true; break;
        }
    }

    // ---------------- Special cards ----------------

    private TextView valueRow(LinearLayout card, String title, boolean sep) {
        if (sep) separator(card);
        LinearLayout row = baseRow(title, null);
        TextView v = label("", 15, Ui.REGULAR, Ui.SECONDARY);
        v.setGravity(Gravity.RIGHT);
        v.setMaxWidth(dp(460));
        row.addView(v);
        card.addView(row);
        return v;
    }

    private void actionRow(LinearLayout card, String title, int color, boolean sep, View.OnClickListener l) {
        if (sep) separator(card);
        LinearLayout row = baseRow(title, null);
        ((TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(0)).setTextColor(color);
        row.setOnClickListener(l);
        row.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22000000), null, Ui.round(Color.WHITE, dp(26), 0, 0)));
        card.addView(row);
    }

    private void statusCard() {
        LinearLayout card = group(getString(R.string.st_status), null);
        final TextView screen = valueRow(card, getString(R.string.st_screen), false);
        final TextView immich = valueRow(card, "Immich", true);
        final TextView cam = valueRow(card, getString(R.string.st_camera), true);
        final TextView wx = valueRow(card, getString(R.string.st_weather), true);
        live.add(new Runnable() { public void run() {
            screen.setText(prefs.isNight() ? getString(R.string.st_night) : getString(R.string.st_on, prefs.awakeMinutes()));
            immich.setText(State.syncStatus == null ? getString(R.string.sync_not_run) : State.syncStatus);
            cam.setText(State.cameraStatus == null ? getString(R.string.cam_off) : State.cameraStatus);
            wx.setText(!prefs.b("weather") ? getString(R.string.st_off) : State.weatherText != null ? State.weatherText + "   " + State.weatherDetail
                    : State.weatherError != null ? getString(R.string.st_error, State.weatherError) : getString(R.string.st_fetching));
        }});

        LinearLayout act = group(null, null);
        actionRow(act, getString(R.string.act_sync), Prefs.BLUE, false, new View.OnClickListener() {
            public void onClick(View v) { ImmichSync.syncNow(SettingsActivity.this); } });
        actionRow(act, getString(R.string.act_test_sleep), Prefs.BLUE, true, new View.OnClickListener() {
            public void onClick(View v) {
                final Context app = getApplicationContext();
                finish();
                new Handler().postDelayed(new Runnable() { public void run() { MotionService.goToSleep(app); } }, 1500);
            } });
    }

    private void motionCard() {
        LinearLayout card = group(getString(R.string.motion_now), null);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(14), dp(20), dp(16));
        final TextView v = label("", 15, Ui.REGULAR, Ui.SECONDARY);
        final IosViews.Meter m = new IosViews.Meter(this);
        col.addView(m, new LinearLayout.LayoutParams(-1, -2));
        v.setPadding(0, dp(10), 0, 0);
        col.addView(v);
        card.addView(col);
        live.add(new Runnable() { public void run() {
            m.set(State.lastScore, State.threshold);
            v.setText(getString(R.string.motion_line, State.lastScore, State.threshold,
                    getString(State.lastScore >= State.threshold ? R.string.motion_yes : R.string.motion_no)));
        }});
    }

    private void homeInfo() {
        LinearLayout card = group(getString(R.string.home_address), null);
        final TextView addr = valueRow(card, getString(R.string.home_tablet), false);
        live.add(new Runnable() { public void run() {
            String ip = ip();
            boolean on = prefs.b("webRemote") || prefs.b("haEnabled");
            addr.setText(on && ip != null ? "http://" + ip + ":" + prefs.i("webPort") : getString(on ? R.string.home_no_network : R.string.home_disabled));
        }});
    }

    private void updateCards() {
        LinearLayout card = group(getString(R.string.upd_version), null);
        final TextView cur = valueRow(card, getString(R.string.upd_installed_v), false);
        final TextView avail = valueRow(card, getString(R.string.upd_server_v), true);
        final TextView st = valueRow(card, getString(R.string.st_status), true);
        LinearLayout notesCard = group(getString(R.string.upd_changes), null);
        final TextView notes = label("", 15, Ui.REGULAR, 0xFF3C3C43);
        notes.setPadding(dp(20), dp(14), dp(20), dp(14));
        notes.setLineSpacing(0, 1.2f);
        notesCard.addView(notes);
        live.add(new Runnable() { public void run() {
            String n = Updater.latestNotes;
            notes.setText(n == null || n.isEmpty() ? "–" : n);
        }});
        live.add(new Runnable() { public void run() {
            cur.setText(Updater.currentName(SettingsActivity.this) + "  (" + Updater.currentCode(SettingsActivity.this) + ")");
            avail.setText(Updater.latestName == null ? "–" : Updater.latestName + "  (" + Updater.latestCode + ")");
            st.setText(Updater.status == null ? getString(R.string.upd_never) : Updater.status);
        }});
        LinearLayout act = group(null, null);
        actionRow(act, getString(R.string.upd_check_now), Prefs.BLUE, false, new View.OnClickListener() {
            public void onClick(View v) {
                final Context app = getApplicationContext();
                MotionService.runOnNet(new Runnable() { public void run() { Updater.check(app); } });
            } });
        actionRow(act, getString(R.string.upd_install), Prefs.GREEN, true, new View.OnClickListener() {
            public void onClick(View v) {
                final Context app = getApplicationContext();
                if (!Updater.available(app)) { Updater.status = getString(R.string.upd_none); return; }
                new Thread(new Runnable() { public void run() { Updater.install(app); } }).start();
            } });
    }

    /** Choice from a long list: auto first, the rest sorted by the shown name. */
    private void pickChoice(final Prefs.Def d) {
        final java.util.List<String> opts = new java.util.ArrayList<>(java.util.Arrays.asList(d.choices));
        final java.text.Collator col = java.text.Collator.getInstance(getResources().getConfiguration().locale);
        java.util.Collections.sort(opts, new java.util.Comparator<String>() {
            public int compare(String a, String b) {
                if (a.equals("auto")) return -1;
                if (b.equals("auto")) return 1;
                return col.compare(L.choice(SettingsActivity.this, d.key, a), L.choice(SettingsActivity.this, d.key, b));
            }
        });
        String[] names = new String[opts.size()];
        int checked = 0;
        for (int i = 0; i < names.length; i++) { names[i] = L.choice(this, d.key, opts.get(i)); if (opts.get(i).equals(prefs.s(d.key))) checked = i; }
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(L.str(this, d.title()))
                .setSingleChoiceItems(names, checked, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface dlg, int which) {
                        prefs.put(d.key, opts.get(which));
                        sideEffects(d.key);
                        dlg.dismiss();
                        showSection(current);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void themeCards() {
        LinearLayout card = group(getString(R.string.th_today), null);
        final TextView today = valueRow(card, getString(R.string.th_today_theme), false);
        final TextView next = valueRow(card, getString(R.string.th_next_show), true);
        live.add(new Runnable() { public void run() {
            java.util.Calendar c = java.util.Calendar.getInstance();
            Holidays.Rules r = Holidays.rules(prefs, SettingsActivity.this);
            Holidays.Theme t = Holidays.pick(r, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH), c.get(java.util.Calendar.HOUR_OF_DAY));
            Holidays.Theme s = Holidays.seasonal(r, c.get(java.util.Calendar.MONTH) + 1);
            today.setText(!prefs.b("themesOn") ? getString(R.string.st_off)
                    : t != null ? L.str(SettingsActivity.this, "th_" + t.id) : s != null ? L.str(SettingsActivity.this, "th_" + s.id) + " · " + getString(R.string.th_every3h) : "–");
            next.setText(!prefs.b("themesOn") ? "–" : State.nextThemeText == null ? "–" : State.nextThemeText);
        }});
        LinearLayout act = group(null, null);
        actionRow(act, getString(R.string.th_show_now), Prefs.PURPLE, false, new View.OnClickListener() {
            public void onClick(View v) { State.pendingTheme = ""; finish(); } });
        actionRow(act, getString(R.string.th_preview), Prefs.PURPLE, true, new View.OnClickListener() {
            public void onClick(View v) {
                final String[] ids = Holidays.PREVIEWS;
                String[] names = new String[ids.length];
                for (int i = 0; i < ids.length; i++) names[i] = L.str(SettingsActivity.this, "th_" + ids[i]);
                new android.app.AlertDialog.Builder(SettingsActivity.this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                        .setTitle(getString(R.string.th_preview))
                        .setItems(names, new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface dlg, int which) { State.pendingTheme = ids[which]; finish(); }
                        })
                        .show();
            } });
    }

    private void systemCards() {
        LinearLayout card = group(getString(R.string.sys_about), null);
        final TextView owner = valueRow(card, getString(R.string.sys_admin), false);
        TextView ver = valueRow(card, getString(R.string.upd_version), true);
        final TextView ipv = valueRow(card, getString(R.string.sys_ip), true);
        final TextView certs = valueRow(card, getString(R.string.sys_certs), true);
        try { ver.setText(getPackageManager().getPackageInfo(getPackageName(), 0).versionName); } catch (Exception ignored) {}
        live.add(new Runnable() { public void run() {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            owner.setText(getString(dpm.isDeviceOwnerApp(getPackageName()) ? R.string.sys_owner
                    : dpm.isAdminActive(new ComponentName(SettingsActivity.this, AdminReceiver.class)) ? R.string.sys_admin_on : R.string.sys_admin_off));
            String ip = ip();
            ipv.setText(ip == null ? "–" : ip);
            certs.setText(State.certCount < 0 ? getString(R.string.st_error, "") : getString(R.string.sys_certs_n, State.certCount));
        }});
        final String crash = CrashLog.last(this);
        if (crash != null) {   // the last crash, readable without a USB cable
            LinearLayout cc = group(getString(R.string.sys_last_crash), getString(R.string.sys_last_crash_ft));
            TextView t = label(crash.length() > 600 ? crash.substring(0, 600) + "…" : crash, 12, Ui.REGULAR, Ui.SECONDARY);
            t.setPadding(dp(18), dp(12), dp(18), dp(12));
            t.setTextIsSelectable(true);
            cc.addView(t);
            actionRow(cc, getString(R.string.sys_last_crash_clear), Prefs.RED, true, new View.OnClickListener() {
                public void onClick(View v) { CrashLog.clear(SettingsActivity.this); showSection(current); } });
        }
        LinearLayout act = group(null, null);
        actionRow(act, getString(R.string.sys_wifi), Prefs.BLUE, false, new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); } });
        actionRow(act, getString(R.string.sys_android), Prefs.BLUE, true, new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(Settings.ACTION_SETTINGS)); } });
    }

    private String ip() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            int a = wm.getConnectionInfo().getIpAddress();
            if (a == 0) return null;
            return (a & 0xFF) + "." + ((a >> 8) & 0xFF) + "." + ((a >> 16) & 0xFF) + "." + ((a >> 24) & 0xFF);
        } catch (Exception e) { return null; }
    }

    // ---------------- Helpers ----------------

    private TextView label(String s, float sp, android.graphics.Typeface tf, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTypeface(tf);
        t.setTextColor(color);
        if (sp >= 30) t.setLetterSpacing(-0.01f);
        return t;
    }

    /** Blur the last shown photo for the background (RenderScript). */
    private Bitmap blur(Bitmap src) {
        if (src == null) return null;
        try {
            int w = Math.max(1, src.getWidth() / 8), hh = Math.max(1, src.getHeight() / 8);
            Bitmap small = Bitmap.createScaledBitmap(src, w, hh, true).copy(Bitmap.Config.ARGB_8888, true);
            RenderScript rs = RenderScript.create(this);
            ScriptIntrinsicBlur s = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs));
            for (int pass = 0; pass < 3; pass++) {
                Allocation in = Allocation.createFromBitmap(rs, small);
                Allocation out = Allocation.createTyped(rs, in.getType());
                s.setRadius(20f);
                s.setInput(in);
                s.forEach(out);
                out.copyTo(small);
            }
            rs.destroy();
            return small;
        } catch (Throwable t) { return null; }
    }
}
