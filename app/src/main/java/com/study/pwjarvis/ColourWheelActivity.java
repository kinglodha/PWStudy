package com.study.pwjarvis;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;

public final class ColourWheelActivity extends Activity {
    static final String COLOUR = "colour";
    private static final String ICON = "icon", TITLE = "title";
    private static final int PANEL = 0xFF171E28, SURFACE = 0xFF0B1017, MUTED = 0xFFBEC8D5;
    private NamedPalette palette;
    private int selected;
    private boolean namesMode, iconMode;
    private LinearLayout shadeRows, listPage;
    private ScrollView wheelScroll;
    private ColourWheelView wheel;
    private TextView family, selectionLabel;
    private ImageView preview;
    private EditText search;
    private Button wheelTab, namesTab, apply;
    private ShadesAdapter adapter;

    static Intent picker(Context context, String title, int current, boolean icon) {
        return new Intent(context, ColourWheelActivity.class).putExtra(TITLE, title)
                .putExtra(COLOUR, current).putExtra(ICON, icon);
    }

    private int dp(int value) { return TweakControls.dp(this, value); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Resource generation errors must not crash Settings when a shade picker opens.
        try {
            palette = new NamedPalette(this);
        } catch (RuntimeException error) {
            android.util.Log.e("TweakPalette", "Unable to load named shades", error);
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Colour shades unavailable")
                    .setMessage("The colour resources could not be loaded. Your saved theme and icon are unchanged.")
                    .setPositiveButton("Back to settings", (dialog, which) -> finish())
                    .setOnCancelListener(dialog -> finish())
                    .show();
            return;
        }
        iconMode = getIntent().getBooleanExtra(ICON, false);
        selected = palette.indexOf(saved == null ? getIntent().getIntExtra(COLOUR, Color.TRANSPARENT)
                : saved.getInt(COLOUR, Color.TRANSPARENT));
        namesMode = saved != null && saved.getBoolean("names");
        LinearLayout screen = column();
        screen.setBackgroundColor(SURFACE);
        screen.setFocusableInTouchMode(true);
        TweakControls.fitSafeArea(this, screen);
        setContentView(screen);

        LinearLayout header = row();
        Button back = control("‹", v -> finish());
        back.setContentDescription("Back");
        back.setTextSize(26);
        header.addView(back, new LinearLayout.LayoutParams(dp(48), -2));
        TextView title = label(getIntent().getStringExtra(TITLE), 22, Color.WHITE, true);
        title.setPadding(dp(8), 0, dp(12), 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        screen.addView(header);

        LinearLayout tabs = row();
        tabs.setPadding(dp(16), dp(4), dp(16), dp(8));
        wheelTab = control("Wheel", v -> switchMode(false));
        namesTab = control("Names", v -> switchMode(true));
        addTab(tabs, wheelTab); addTab(tabs, namesTab);
        screen.addView(tabs);
        wheelScroll = new ScrollView(this);
        wheelScroll.setFillViewport(true);
        LinearLayout wheelPage = column();
        wheelPage.setPadding(dp(16), 0, dp(16), dp(12));
        wheel = new ColourWheelView(this, palette, this::select);
        LinearLayout wheelHeader = row();
        family = label("", 16, Color.WHITE, true);
        family.setPadding(dp(4), 0, dp(4), 0);
        wheelHeader.addView(family, new LinearLayout.LayoutParams(0, -2, 1));
        Button zoom = control("Zoom in", v -> {
            wheel.setZoomed(!wheel.isZoomed());
            ((Button) v).setText(wheel.isZoomed() ? "Fit wheel" : "Zoom in");
        });
        wheelHeader.addView(zoom); wheelPage.addView(wheelHeader);
        wheelPage.addView(wheel, new LinearLayout.LayoutParams(-1, -2));
        shadeRows = column(); wheelPage.addView(shadeRows);
        TextView credit = label("Colour wheel by Warren Mars", 12, MUTED, false);
        credit.setGravity(Gravity.CENTER); credit.setPadding(0, dp(8), 0, dp(8)); wheelPage.addView(credit);
        wheelScroll.addView(wheelPage);
        screen.addView(wheelScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        buildNames(screen);

        LinearLayout footer = row();
        footer.setBackgroundColor(PANEL);
        footer.setPadding(dp(16), dp(8), dp(12), dp(8));
        preview = new ImageView(this);
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        footer.addView(preview, new LinearLayout.LayoutParams(dp(36), dp(36)));
        selectionLabel = label("", 15, Color.WHITE, true);
        selectionLabel.setPadding(dp(10), 0, dp(6), 0);
        selectionLabel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        footer.addView(selectionLabel, new LinearLayout.LayoutParams(0, -2, 1));
        apply = control("Apply", v -> {
            if (selected < 0) return;
            setResult(RESULT_OK, new Intent().putExtra(COLOUR, palette.colours[selected]));
            finish();
        });
        footer.addView(apply);
        screen.addView(footer);
        if (saved != null) search.setText(saved.getString("query", ""));
        switchMode(namesMode);
        select(selected);
        if (saved != null) wheelScroll.post(() -> {
            wheelScroll.scrollTo(0, saved.getInt("scroll"));
            if (saved.getBoolean("zoomed")) { wheel.setZoomed(true); zoom.setText("Fit wheel"); }
        });
    }

    private void addTab(LinearLayout row, Button button) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(2), 0, dp(2), 0);
        row.addView(button, lp);
    }

    private void buildNames(LinearLayout screen) {
        listPage = column(); listPage.setPadding(dp(18), 0, dp(18), 0);
        search = new EditText(this);
        search.setSingleLine(true); search.setHint("Search colour names");
        search.setTextColor(Color.WHITE); search.setHintTextColor(MUTED);
        listPage.addView(search);
        ListView list = new ListView(this);
        adapter = new ShadesAdapter(); adapter.filter("");
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> select(adapter.getItem(pos)));
        listPage.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView empty = label("No matching colours", 16, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        listPage.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        list.setEmptyView(empty);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                adapter.filter(s.toString()); list.setSelection(0);
            }
            public void afterTextChanged(Editable s) {}
        });
        screen.addView(listPage, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void switchMode(boolean names) {
        namesMode = names;
        if (!names && search.hasFocus()) {
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(), 0);
            search.clearFocus();
        }
        wheelScroll.setVisibility(names ? View.GONE : View.VISIBLE);
        listPage.setVisibility(names ? View.VISIBLE : View.GONE);
        styleTab(wheelTab, !names); styleTab(namesTab, names);
    }

    private void styleTab(Button tab, boolean active) {
        tab.setSelected(active);
        tab.setBackground(TweakControls.surface(this, active ? 0xFFCEE6FF : PANEL, Color.TRANSPARENT, 12));
        tab.setTextColor(active ? 0xFF12263A : Color.WHITE);
    }

    private void select(int index) {
        selected = index;
        wheel.setSelection(index);
        int first = index < 0 ? 0 : index - index % NamedPalette.RINGS;
        family.setText(palette.names[first + 2] + " shades");
        shadeRows.removeAllViews();
        for (int i = first; i < first + NamedPalette.RINGS; i++) {
            final int position = i;
            TextView shade = shadeRow(null, i);
            shade.setFocusable(true);
            shade.setOnClickListener(v -> select(position));
            shadeRows.addView(shade);
        }
        adapter.notifyDataSetChanged();
        apply.setEnabled(index >= 0); apply.setAlpha(index < 0 ? .45f : 1f);
        if (index < 0) { selectionLabel.setText("Choose a colour"); preview.setImageDrawable(null); return; }
        int colour = palette.colours[index];
        if (iconMode) preview.setImageResource(palette.icons[index]); else preview.setImageDrawable(dot(colour));
        selectionLabel.setText(palette.names[index] + "\n" + AdvancedColours.toHex(colour, false));
    }

    private GradientDrawable dot(int colour) {
        GradientDrawable swatch = new GradientDrawable(); swatch.setShape(GradientDrawable.OVAL);
        swatch.setColor(colour); swatch.setStroke(dp(1), 0xFF87929E); swatch.setBounds(0, 0, dp(26), dp(26));
        swatch.setSize(dp(26), dp(26)); return swatch;
    }

    private TextView shadeRow(View recycled, int index) {
        TextView item = recycled == null ? label("", 16, Color.WHITE, false) : (TextView) recycled;
        item.setMinHeight(dp(48)); item.setPadding(dp(8), dp(6), dp(8), dp(6)); item.setGravity(Gravity.CENTER_VERTICAL);
        item.setCompoundDrawablePadding(dp(12));
        item.setCompoundDrawablesRelative(dot(palette.colours[index]), null, null, null);
        item.setText(palette.names[index] + (index == selected ? "   ✓" : ""));
        item.setContentDescription(palette.names[index] + (index == selected ? ", selected" : ""));
        item.setSelected(index == selected);
        item.setBackground(TweakControls.surface(this, index == selected ? PANEL : SURFACE, Color.TRANSPARENT, 8));
        return item;
    }

    private final class ShadesAdapter extends BaseAdapter {
        private final ArrayList<Integer> matched = new ArrayList<>();
        void filter(String value) {
            String term = value.trim().toLowerCase(Locale.ROOT);
            matched.clear();
            for (int i = 0; i < palette.names.length; i++) {
                if (palette.names[i].toLowerCase(Locale.ROOT).contains(term)) matched.add(i);
            }
            notifyDataSetChanged();
        }
        public int getCount() { return matched.size(); }
        public Integer getItem(int position) { return matched.get(position); }
        public long getItemId(int position) { return getItem(position); }
        public View getView(int position, View recycled, ViewGroup parent) { return shadeRow(recycled, getItem(position)); }
    }

    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private Button control(String text, View.OnClickListener listener) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false); b.setMinimumHeight(dp(48));
        b.setTextColor(Color.WHITE); b.setBackgroundTintList(null);
        b.setBackground(TweakControls.surface(this, PANEL, 0xFF455365, 12)); b.setOnClickListener(listener); return b;
    }
    private TextView label(String text, int size, int colour, boolean bold) {
        TextView t = new TextView(this); t.setText(text); t.setTextSize(size); t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        // Palette initialization may fail before the picker views are created.
        // Android can still request saved state while the error dialog is visible.
        if (palette == null || search == null || wheelScroll == null || wheel == null) return;
        if (selected >= 0 && selected < palette.colours.length) {
            out.putInt(COLOUR, palette.colours[selected]);
        }
        out.putBoolean("names", namesMode); out.putString("query", search.getText().toString());
        out.putInt("scroll", wheelScroll.getScrollY()); out.putBoolean("zoomed", wheel.isZoomed());
    }
}
