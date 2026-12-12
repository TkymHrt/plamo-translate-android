package dev.rodin.mt;

import android.app.Dialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.function.Consumer;

/** A searchable, single-choice list. Recent languages come first, without duplicates. */
final class LanguagePicker extends BaseAdapter {
    private final AppUi ui;
    private final Language selected;
    private final boolean source;
    private final LinkedHashSet<Language> choices = new LinkedHashSet<>();
    private final ArrayList<Language> visible = new ArrayList<>();

    LanguagePicker(AppUi ui, boolean source, Language selected, String recent) {
        this.ui = ui;
        this.source = source;
        this.selected = selected;
        if (source) choices.add(Language.AUTO);
        for (String code : recent.split(",")) {
            Language item = Language.find(code, null);
            if (item != null && item != Language.AUTO) choices.add(item);
        }
        for (Language item : Language.values()) if (item != Language.AUTO) choices.add(item);
        visible.addAll(choices);
    }

    Dialog show(Consumer<Language> onPick) {
        var root = ui.column();
        var dialog = ui.screen(source ? "原文の言語" : "訳文の言語", root);
        var search = new EditText(ui.context);
        search.setSingleLine();
        search.setHint("言語名や言語コードで検索");
        search.setTextColor(ui.ink);
        search.setHintTextColor(ui.muted);
        search.setTextSize(16);
        search.setMinHeight(ui.dp(50));
        search.setBackground(ui.shape(ui.page, 16, 0));
        search.setCompoundDrawables(ui.icon(R.drawable.ic_search, 21, ui.muted), null, null, null);
        search.setCompoundDrawablePadding(ui.dp(10));
        ui.pad(search, 14, 9);
        ui.append(root, search, 10);
        var list = new ListView(ui.context);
        list.setDivider(null);
        list.setAdapter(this);
        list.setOnItemClickListener((p, v, position, id) -> {
            dialog.dismiss();
            onPick.accept(getItem(position));
        });
        var empty = ui.text("該当する言語がありません", 16, ui.muted);
        empty.setGravity(Gravity.CENTER);
        ui.append(root, empty, 24);
        list.setEmptyView(empty);
        ui.append(root, list, 8);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable e) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                visible.clear();
                String query = s.toString().strip();
                for (Language item : choices) {
                    if (!query.isEmpty() && item.code.equalsIgnoreCase(query)) visible.add(0, item);
                    else if (item.matches(query)) visible.add(item);
                }
                notifyDataSetChanged();
                list.setSelection(0);
            }
        });
        dialog.show();
        return dialog;
    }

    @Override public int getCount() { return visible.size(); }
    @Override public Language getItem(int position) { return visible.get(position); }
    @Override public long getItemId(int position) { return getItem(position).ordinal(); }
    @Override public View getView(int position, View recycled, ViewGroup parent) {
        LinearLayout row = (LinearLayout)recycled;
        if (row == null) {
            row = ui.row();
            row.setMinimumHeight(ui.dp(62));
            ui.pad(row, 14, 8);
            var names = ui.column();
            ui.append(names, ui.text("", 16, ui.ink), 0);
            ui.append(names, ui.text("", 13, ui.muted), 0);
            ui.expand(row, names);
            row.addView(ui.text("", 14, ui.muted));
        }
        Language language = getItem(position);
        boolean current = language == selected;
        var names = (LinearLayout)row.getChildAt(0);
        var label = (TextView)names.getChildAt(0);
        label.setText(language.label);
        label.setTextColor(current ? ui.accent : ui.ink);
        var local = (TextView)names.getChildAt(1);
        local.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        local.setText(language.localName);
        local.setVisibility(language.localName.equals(language.label) || language == Language.AUTO ? View.GONE : View.VISIBLE);
        var code = (TextView)row.getChildAt(1);
        code.setText(language.code);
        code.setCompoundDrawablePadding(ui.dp(8));
        code.setCompoundDrawables(null, null, current ? ui.icon(R.drawable.ic_check, 22, ui.accent) : null, null);
        row.setBackground(current ? ui.shape(ui.soft, 16, 0) : null);
        row.setStateDescription(current ? "選択中" : null);
        return row;
    }
}
