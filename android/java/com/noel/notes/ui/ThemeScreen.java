package com.noel.notes.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.noel.notes.R;

import java.util.Arrays;
import java.util.Locale;

/**
 * Tela de cores do app: paletas prontas, ajuste fino de quatro acentos (principal, secundária,
 * terciária, destaque) e prévia ao vivo. Cada toque grava em Ui + SharedPreferences; ao sair, a
 * Activity recria a interface para repintar tudo (abas, gaveta, ícones, aurora e gráficos).
 */
public final class ThemeScreen extends FrameLayout {

    public interface Host {
        void closeTheme(ThemeScreen screen, boolean changed);
    }

    private static final float HEADER_DP = 56f;
    private static final String[] SLOT_NAMES = {"Principal", "Secundária", "Terciária", "Destaque"};

    private final Host host;
    private final LinearLayout header;
    private final ScrollView scroll;
    private final LinearLayout content;

    private final int[] slots = new int[4];
    private final int[] original = new int[4];
    private int slot = 0;
    private boolean changed = false;

    public ThemeScreen(Context c, Host host) {
        super(c);
        this.host = host;
        setClickable(true);
        setBackgroundColor(0xFF070A12);

        // ------------------------------------------------------------ barra
        header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dpi(10), Ui.dpi(8), Ui.dpi(10), Ui.dpi(8));
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(0xF20A0E18);
        hbg.setStroke(Math.max(1, Ui.dpi(1f)), 0x1FFFFFFF);
        header.setBackground(hbg);

        GlassButton backBtn = new GlassButton(c, R.drawable.ic_chevron_left, Ui.INK, 40f);
        backBtn.setContentDescription("Voltar e aplicar as cores");
        Ui.bindClick(backBtn, new Runnable() {
            @Override
            public void run() {
                handleBack();
            }
        });
        header.addView(backBtn);

        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(c);
        title.setText("Cores do app");
        Ui.tf(title, 17f, Ui.INK, Ui.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(title);
        TextView sub = new TextView(c);
        sub.setText("4 ACENTOS · TROCA NA HORA");
        Ui.tf(sub, 9.5f, Ui.INK3, Ui.MONO);
        sub.setLetterSpacing(0.1f);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Ui.dpi(3);
        titles.addView(sub, subLp);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dpi(10);
        tlp.rightMargin = Ui.dpi(8);
        header.addView(titles, tlp);

        TextView resetPill = ExtrasKit.pill(c, "Padrão", Ui.INK2, false, new Runnable() {
            @Override
            public void run() {
                restoreDefault();
            }
        });
        resetPill.setContentDescription("Restaurar a paleta de fábrica");
        header.addView(resetPill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addView(header, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dpi(HEADER_DP), Gravity.TOP));

        // ------------------------------------------------------------ conteúdo rolável
        scroll = new ScrollView(c);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);

        content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dpi(18), Ui.dpi(12), Ui.dpi(18), Ui.dpi(28));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        slp.topMargin = Ui.dpi(HEADER_DP);
        addView(scroll, slp);
    }

    /** Respeita a status bar e a barra de navegação/teclado. */
    public void applyInsets(int top, int bottom) {
        header.setPadding(Ui.dpi(10), top + Ui.dpi(8), Ui.dpi(10), Ui.dpi(8));
        content.setPadding(Ui.dpi(18), Ui.dpi(12), Ui.dpi(18), bottom + Ui.dpi(28));
    }

    /** Preenche a tela com o estado atual da paleta. */
    public void open() {
        int[] now = Ui.themeColors();
        System.arraycopy(now, 0, slots, 0, 4);
        System.arraycopy(now, 0, original, 0, 4);
        slot = 0;
        changed = false;
        rebuild(0);
    }

    /** Back físico/botão: devolve se a paleta mudou para a Activity decidir recriar a UI. */
    public boolean handleBack() {
        host.closeTheme(this, changed);
        return true;
    }

    // ------------------------------------------------------------------ estado

    private int scrollY() {
        return scroll == null ? 0 : scroll.getScrollY();
    }

    private void restoreDefault() {
        Ui.resetTheme(getContext());
        int[] now = Ui.themeColors();
        System.arraycopy(now, 0, slots, 0, 4);
        changed = !Arrays.equals(slots, original);
        rebuild(scrollY());
    }

    /** Grava a paleta escolhida, recalcula se mudou e repinta a prévia e os seletores. */
    private void commit() {
        Ui.saveTheme(getContext(), slots[0], slots[1], slots[2], slots[3]);
        changed = !Arrays.equals(slots, original);
        rebuild(scrollY());
    }

    private void rebuild(final int keepY) {
        content.removeAllViews();

        content.addView(sectionLabel("PRÉVIA"));
        content.addView(buildPreview(), topLp(10));

        content.addView(sectionLabel("PALETAS"), topLp(22));
        content.addView(buildPresets(), topLp(10));

        content.addView(sectionLabel("AJUSTE FINO"), topLp(22));
        TextView hint = new TextView(getContext());
        hint.setText("Escolha qual acento ajustar e toque em uma cor. Tudo é aplicado na hora, em todas as telas.");
        Ui.tf(hint, 13f, Ui.INK2, Ui.REGULAR);
        hint.setLineSpacing(Ui.dp(3), 1f);
        content.addView(hint, topLp(8));
        content.addView(buildSlots(), topLp(12));
        content.addView(buildSwatches(), topLp(12));

        TextView foot = new TextView(getContext());
        foot.setText("As cores valem para o app inteiro: abas, gaveta, botões, ícones, aurora, gráficos e mapa de calor. O verde continua reservado às células de atividade.");
        Ui.tf(foot, 12f, Ui.INK3, Ui.REGULAR);
        foot.setLineSpacing(Ui.dp(3), 1f);
        content.addView(foot, topLp(18));

        final Context c = getContext();
        TextView reset = Sheets.secondaryButton(c, "Restaurar padrão", new Runnable() {
            @Override
            public void run() {
                restoreDefault();
            }
        });
        GradientButton done = new GradientButton(c, "Concluir");
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handleBack();
            }
        });
        content.addView(Sheets.buttonRow(c, reset, done), topLp(16));

        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.scrollTo(0, keepY);
            }
        });
    }

    // ------------------------------------------------------------------ blocos

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        Ui.tf(tv, 9.5f, Ui.INK3, Ui.MONO);
        tv.setLetterSpacing(0.12f);
        return tv;
    }

    private LinearLayout.LayoutParams topLp(float topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dpi(topDp);
        return lp;
    }

    private View buildPreview() {
        Context c = getContext();
        GlassCardView card = new GlassCardView(c);
        card.setRadiusDp(22f);
        card.setAccent(Ui.CYAN);
        card.setGlowStrength(0.16f);
        card.setTilt(true);
        card.setPadding(Ui.dpi(16), Ui.dpi(15), Ui.dpi(16), Ui.dpi(15));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(c);
        t.setText("Rascunho de prévia");
        Ui.tf(t, 17.5f, Ui.INK, Ui.MEDIUM);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tag = new TextView(c);
        tag.setText("NOVO");
        Ui.tf(tag, 9.5f, Ui.DARK_TEXT, Ui.MONO);
        tag.setLetterSpacing(0.05f);
        tag.setPadding(Ui.dpi(9), Ui.dpi(4), Ui.dpi(9), Ui.dpi(4));
        GradientDrawable tagBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Ui.mix(Ui.CYAN, 0xFFFFFFFF, 0.16f), Ui.mix(Ui.CYAN, 0xFF000000, 0.04f)});
        tagBg.setCornerRadius(Ui.dp(100));
        tag.setBackground(tagBg);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.leftMargin = Ui.dpi(8);
        top.addView(tag, tagLp);
        col.addView(top);

        TextView body = new TextView(c);
        body.setText("Assim ficam cartões, botões, ícones e gráficos com a paleta escolhida.");
        Ui.tf(body, 13.5f, Ui.INK2, Ui.REGULAR);
        body.setLineSpacing(Ui.dp(3), 1f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dpi(7);
        col.addView(body, blp);

        LinearLayout chips = new LinearLayout(c);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        int[] colors = {Ui.CYAN, Ui.VIOLET, Ui.PINK, Ui.AMBER};
        String[] names = {"Hoje", "Seg", "Tag", "Prazo"};
        for (int i = 0; i < 4; i++) {
            TextView ch = new TextView(c);
            ch.setText(names[i]);
            Ui.tf(ch, 10.5f, colors[i], Ui.MONO);
            ch.setSingleLine(true);
            ch.setPadding(Ui.dpi(9), Ui.dpi(5), Ui.dpi(9), Ui.dpi(5));
            ch.setBackground(Ui.roundRect(100f, Ui.alpha(colors[i], 0.14f), Ui.alpha(colors[i], 0.36f), 1f));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                clp.leftMargin = Ui.dpi(6);
            }
            chips.addView(ch, clp);
        }
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chlp.topMargin = Ui.dpi(11);
        col.addView(chips, chlp);

        View bar = new View(c);
        GradientDrawable barBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Ui.CYAN, Ui.VIOLET, Ui.PINK});
        barBg.setCornerRadius(Ui.dp(100));
        bar.setBackground(barBg);
        LinearLayout.LayoutParams barlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dpi(6));
        barlp.topMargin = Ui.dpi(13);
        col.addView(bar, barlp);

        card.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private View buildPresets() {
        Context c = getContext();
        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 3; col++) {
                final int idx = r * 3 + col;
                View tile = presetTile(c, idx);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (col > 0) {
                    lp.leftMargin = Ui.dpi(8);
                }
                row.addView(tile, lp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r > 0) {
                rlp.topMargin = Ui.dpi(8);
            }
            grid.addView(row, rlp);
        }
        return grid;
    }

    private View presetTile(Context c, final int idx) {
        final int[] preset = Ui.PRESETS[idx];
        boolean active = Arrays.equals(preset, slots);

        GlassCardView card = new GlassCardView(c);
        card.setRadiusDp(16f);
        card.setAccent(preset[0]);
        card.setGlowStrength(active ? 0.22f : 0.1f);
        card.setTilt(true);
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription("Paleta " + Ui.PRESET_NAMES[idx]);
        if (active) {
            card.setForeground(Ui.roundRect(16f, 0x00000000, Ui.alpha(preset[0], 0.85f), 1.6f));
            card.setClipToOutline(true);
        }

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dpi(11), Ui.dpi(11), Ui.dpi(11), Ui.dpi(10));

        LinearLayout dots = new LinearLayout(c);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            View d = new View(c);
            d.setBackground(Ui.roundRect(100f, preset[i], 0, 0));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dpi(13), Ui.dpi(13));
            if (i > 0) {
                dlp.leftMargin = Ui.dpi(4);
            }
            dots.addView(d, dlp);
        }
        col.addView(dots);

        LinearLayout nameRow = new LinearLayout(c);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(c);
        name.setText(Ui.PRESET_NAMES[idx]);
        Ui.tf(name, 12.5f, active ? Ui.INK : Ui.INK2, active ? Ui.MEDIUM : Ui.REGULAR);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (active) {
            ImageView chk = new ImageView(c);
            chk.setImageDrawable(Ui.icon(c, R.drawable.ic_check, preset[0]));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dpi(13), Ui.dpi(13));
            clp.leftMargin = Ui.dpi(4);
            nameRow.addView(chk, clp);
        }
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dpi(9);
        col.addView(nameRow, nlp);

        card.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.bindClick(card, new Runnable() {
            @Override
            public void run() {
                System.arraycopy(preset, 0, slots, 0, 4);
                commit();
            }
        });
        return card;
    }

    private View buildSlots() {
        Context c = getContext();
        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 2; col++) {
                final int idx = r * 2 + col;
                int color = slots[idx];
                boolean on = idx == slot;

                LinearLayout cell = new LinearLayout(c);
                cell.setOrientation(LinearLayout.HORIZONTAL);
                cell.setGravity(Gravity.CENTER_VERTICAL);
                cell.setBackground(Ui.roundRect(15f, on ? Ui.alpha(color, 0.24f) : 0x12FFFFFF,
                        on ? Ui.alpha(color, 0.95f) : 0x26FFFFFF, on ? 1.6f : 1f));
                cell.setPadding(Ui.dpi(12), Ui.dpi(11), Ui.dpi(10), Ui.dpi(11));
                cell.setClickable(true);
                cell.setFocusable(true);
                cell.setContentDescription(SLOT_NAMES[idx] + " " + hex(color));

                View dot = new View(c);
                dot.setBackground(Ui.roundRect(100f, color, 0, 0));
                cell.addView(dot, new LinearLayout.LayoutParams(Ui.dpi(11), Ui.dpi(11)));

                TextView tv = new TextView(c);
                tv.setText(SLOT_NAMES[idx]);
                Ui.tf(tv, 13.5f, on ? Ui.INK : Ui.INK2, on ? Ui.MEDIUM : Ui.REGULAR);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tlp.leftMargin = Ui.dpi(9);
                cell.addView(tv, tlp);

                Ui.bindClick(cell, new Runnable() {
                    @Override
                    public void run() {
                        slot = idx;
                        rebuild(scrollY());
                    }
                });

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (col > 0) {
                    lp.leftMargin = Ui.dpi(8);
                }
                row.addView(cell, lp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r > 0) {
                rlp.topMargin = Ui.dpi(8);
            }
            grid.addView(row, rlp);
        }
        return grid;
    }

    private View buildSwatches() {
        Context c = getContext();
        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 4; col++) {
                final int color = Ui.SWATCHES[r * 4 + col];
                boolean selected = slots[slot] == color;

                FrameLayout cell = new FrameLayout(c);
                cell.setBackground(Ui.roundRect(100f, color, selected ? 0xFFFFFFFF : 0x30FFFFFF,
                        selected ? 2.6f : 1f));
                cell.setClickable(true);
                cell.setFocusable(true);
                cell.setContentDescription("Cor " + hex(color));
                if (selected) {
                    ImageView chk = new ImageView(c);
                    chk.setImageDrawable(Ui.icon(c, R.drawable.ic_check, Ui.DARK_TEXT));
                    chk.setLayoutParams(new FrameLayout.LayoutParams(
                            Ui.dpi(18), Ui.dpi(18), Gravity.CENTER));
                    cell.addView(chk);
                }
                Ui.bindClick(cell, new Runnable() {
                    @Override
                    public void run() {
                        slots[slot] = color;
                        commit();
                    }
                });

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dpi(44), 1f);
                if (col > 0) {
                    lp.leftMargin = Ui.dpi(8);
                }
                row.addView(cell, lp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r > 0) {
                rlp.topMargin = Ui.dpi(8);
            }
            grid.addView(row, rlp);
        }
        return grid;
    }

    private static String hex(int color) {
        return String.format(Locale.US, "#%06X", color & 0xFFFFFF);
    }
}
