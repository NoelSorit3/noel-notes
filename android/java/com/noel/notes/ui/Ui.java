package com.noel.notes.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import com.noel.notes.R;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.Date;
import java.util.Locale;

/** Utilidades de estilo, tipografia, datas e JSON compartilhadas pela UI. */
public final class Ui {

    // Paleta: sem verde em texto. Verde só existe nas células do mapa de contribuições.
    // BG, INK* e DANGER são fixos; os quatro acentos são configuráveis (Configurações > Cores).
    public static final int BG = 0xFF06070D;
    public static final int INK = 0xFFF3F6FC;
    public static final int INK2 = 0xFFA6B0C6;
    public static final int INK3 = 0xFF6B7690;
    public static int CYAN = 0xFF46D9FF;   // principal
    public static int VIOLET = 0xFF9B7BFF; // secundária
    public static int PINK = 0xFFFF6FB5;   // terciária
    public static int AMBER = 0xFFFFC46B;  // destaque
    public static final int DANGER = 0xFFFF5C7A;
    public static final int DARK_TEXT = 0xFF06101C;

    public static final int REGULAR = 0;
    public static final int MEDIUM = 1;
    public static final int BOLD = 2;
    public static final int MONO = 3;

    // padrão de fábrica
    private static final int DEF_CYAN = 0xFF46D9FF;
    private static final int DEF_VIOLET = 0xFF9B7BFF;
    private static final int DEF_PINK = 0xFFFF6FB5;
    private static final int DEF_AMBER = 0xFFFFC46B;
    private static final String PREF_FILE = "noel_notes";
    private static final String KEY_A = "theme_a";
    private static final String KEY_B = "theme_b";
    private static final String KEY_C = "theme_c";
    private static final String KEY_D = "theme_d";

    private static int[] ACCENTS = {CYAN, VIOLET, PINK};

    /** Amostras oferecidas em Configurações > Cores (sem verde: texto verde é proibido no app). */
    public static final int[] SWATCHES = {
            0xFF46D9FF, 0xFF38BDF8, 0xFF5B8DEF, 0xFF6366F1,
            0xFF9B7BFF, 0xFFB57BFF, 0xFFE879F9, 0xFFFF6FB5,
            0xFFFF8FB8, 0xFFFF5C7A, 0xFFFF7A59, 0xFFFFA24B,
            0xFFFFC46B, 0xFFFFD166, 0xFF93A6C4, 0xFFE3EAF6,
    };

    /** Paletas prontas: nome + principal, secundária, terciária, destaque. */
    public static final String[] PRESET_NAMES = {
            "Neon", "Aurora", "Oceano", "Vulcão", "Orquídea", "Gelo"};
    public static final int[][] PRESETS = {
            {0xFF46D9FF, 0xFF9B7BFF, 0xFFFF6FB5, 0xFFFFC46B},
            {0xFF7AA8FF, 0xFFB48CFF, 0xFFFF8FC4, 0xFFFFD27A},
            {0xFF38BDF8, 0xFF4F8DFF, 0xFF7DD3FC, 0xFFA5B4FC},
            {0xFFFF8A5C, 0xFFFF6F91, 0xFFFFC46B, 0xFFFFE08A},
            {0xFFE879F9, 0xFFA78BFA, 0xFFFF8FC4, 0xFFFFC46B},
            {0xFFB8D4FF, 0xFF8AB4FF, 0xFFC4B5FD, 0xFFFDE68A},
    };

    public static final String[] MONTHS_SHORT = {
            "jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez"};
    public static final String[] MONTHS_FULL = {
            "janeiro", "fevereiro", "março", "abril", "maio", "junho",
            "julho", "agosto", "setembro", "outubro", "novembro", "dezembro"};
    public static final String[] WEEKDAYS_FULL = {
            "domingo", "segunda-feira", "terça-feira", "quarta-feira",
            "quinta-feira", "sexta-feira", "sábado"};
    public static final String[] WEEKDAYS_SHORT = {"dom", "seg", "ter", "qua", "qui", "sex", "sáb"};

    private static Typeface[] fonts;
    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("HH:mm", new Locale("pt", "BR"));

    private Ui() {
    }

    /** Carrega as fontes uma única vez. Chamar antes de qualquer widget. */
    public static void init(Context c) {
        if (fonts != null) {
            return;
        }
        Resources r = c.getResources();
        fonts = new Typeface[]{
                r.getFont(R.font.space_grotesk_regular),
                r.getFont(R.font.space_grotesk_medium),
                r.getFont(R.font.space_grotesk_bold),
                r.getFont(R.font.plex_mono_medium),
        };
    }

    // ------------------------------------------------------------------ tema (cores do app)

    /** Lê a paleta salva em SharedPreferences; sem preferência, mantém a de fábrica. */
    public static void loadTheme(Context c) {
        SharedPreferences p = c.getApplicationContext()
                .getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE);
        applyColors(
                p.getInt(KEY_A, DEF_CYAN),
                p.getInt(KEY_B, DEF_VIOLET),
                p.getInt(KEY_C, DEF_PINK),
                p.getInt(KEY_D, DEF_AMBER));
    }

    /** Troca a paleta em memória e persiste; o recreate da Activity repinta tudo com ela. */
    public static void saveTheme(Context c, int primary, int secondary, int tertiary, int highlight) {
        applyColors(primary, secondary, tertiary, highlight);
        c.getApplicationContext().getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_A, primary)
                .putInt(KEY_B, secondary)
                .putInt(KEY_C, tertiary)
                .putInt(KEY_D, highlight)
                .apply();
    }

    public static void resetTheme(Context c) {
        saveTheme(c, DEF_CYAN, DEF_VIOLET, DEF_PINK, DEF_AMBER);
    }

    /** true quando a paleta atual é a de fábrica. */
    public static boolean isDefaultTheme() {
        return CYAN == DEF_CYAN && VIOLET == DEF_VIOLET && PINK == DEF_PINK && AMBER == DEF_AMBER;
    }

    /** Cópia da paleta atual: {principal, secundária, terciária, destaque}. */
    public static int[] themeColors() {
        return new int[]{CYAN, VIOLET, PINK, AMBER};
    }

    private static void applyColors(int primary, int secondary, int tertiary, int highlight) {
        CYAN = primary;
        VIOLET = secondary;
        PINK = tertiary;
        AMBER = highlight;
        ACCENTS = new int[]{CYAN, VIOLET, PINK};
    }

    public static float dp(float v) {
        return v * Resources.getSystem().getDisplayMetrics().density;
    }

    public static int dpi(float v) {
        return Math.round(dp(v));
    }

    public static float sp(float v) {
        return v * Resources.getSystem().getDisplayMetrics().scaledDensity;
    }

    public static Typeface font(int style) {
        return fonts[style];
    }

    /** Aplica tamanho, cor e fonte num TextView. */
    public static TextView tf(TextView tv, float sizeSp, int color, int font) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(sizeSp));
        tv.setTextColor(color);
        tv.setTypeface(fonts[font]);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    public static int alpha(int color, float a) {
        int al = Math.max(0, Math.min(255, Math.round(a * 255f)));
        return (color & 0x00FFFFFF) | (al << 24);
    }

    public static int withAlpha(int color, int alpha255) {
        int al = Math.max(0, Math.min(255, alpha255));
        return (color & 0x00FFFFFF) | (al << 24);
    }

    public static int mix(int a, int b, float t) {
        float u = 1f - t;
        int aa = Math.round(((a >>> 24) & 0xFF) * u + ((b >>> 24) & 0xFF) * t);
        int rr = Math.round(((a >>> 16) & 0xFF) * u + ((b >>> 16) & 0xFF) * t);
        int gg = Math.round(((a >>> 8) & 0xFF) * u + ((b >>> 8) & 0xFF) * t);
        int bb = Math.round((a & 0xFF) * u + (b & 0xFF) * t);
        return (aa << 24) | (rr << 16) | (gg << 8) | bb;
    }

    public static int accentFor(long key) {
        return ACCENTS[(int) Math.floorMod(key, 3)];
    }

    /** Drawable vetorial já tintado. */
    public static Drawable icon(Context c, int res, int color) {
        Drawable d = c.getDrawable(res);
        if (d == null) {
            return null;
        }
        d = d.mutate();
        d.setTint(color);
        return d;
    }

    public static GradientDrawable roundRect(float radiusDp, int fill, int strokeColor, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(radiusDp));
        g.setColor(fill);
        if (strokeDp > 0f) {
            g.setStroke(Math.max(1, dpi(strokeDp)), strokeColor);
        }
        return g;
    }

    /** Fundo de campo/glass para EditText e caixas. */
    public static GradientDrawable fieldBg(float radiusDp) {
        return roundRect(radiusDp, 0x14FFFFFF, 0x26FFFFFF, 1f);
    }

    public static GradientDrawable chipBg(boolean selected, int accent) {
        if (selected) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{mix(accent, 0xFFFFFFFF, 0.16f), mix(accent, 0xFF000000, 0.04f)});
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(dp(100));
            return g;
        }
        return roundRect(100f, 0x14FFFFFF, 0x26FFFFFF, 1f);
    }

    /** Chip de filtro/etiqueta: mono, pílula, selecionado = acento sólido com texto escuro. */
    public static TextView chip(Context c, String label, boolean selected, int accent) {
        TextView tv = new TextView(c);
        tv.setText(label);
        tf(tv, 12.5f, selected ? DARK_TEXT : INK2, MONO);
        tv.setLetterSpacing(0.02f);
        tv.setSingleLine(true);
        tv.setPadding(dpi(13), dpi(8), dpi(13), dpi(8));
        tv.setBackground(chipBg(selected, accent));
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    /** Ripple padrão de tema para linhas clicáveis. */
    public static Drawable selectable(Context c) {
        TypedValue out = new TypedValue();
        if (c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
            Drawable d = c.getDrawable(out.resourceId);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    public static void bindClick(View v, final Runnable r) {
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                r.run();
            }
        });
    }

    // ------------------------------------------------------------------ datas

    public static int today() {
        return (int) LocalDate.now().toEpochDay();
    }

    public static int epochDay(int year, int month, int day) {
        return (int) LocalDate.of(year, month, day).toEpochDay();
    }

    public static String formatDayShort(int day) {
        LocalDate d = LocalDate.ofEpochDay(day);
        return d.getDayOfMonth() + " " + MONTHS_SHORT[d.getMonthValue() - 1];
    }

    public static String formatDayMedium(int day) {
        int t = today();
        if (day == t) {
            return "Hoje";
        }
        if (day == t - 1) {
            return "Ontem";
        }
        if (day == t + 1) {
            return "Amanhã";
        }
        LocalDate d = LocalDate.ofEpochDay(day);
        String s = d.getDayOfMonth() + " " + MONTHS_SHORT[d.getMonthValue() - 1];
        if (d.getYear() != LocalDate.now().getYear()) {
            s += " " + d.getYear();
        }
        return s;
    }

    public static String formatFullDate(int day) {
        LocalDate d = LocalDate.ofEpochDay(day);
        int wd = d.getDayOfWeek().getValue() % 7;
        String s = WEEKDAYS_FULL[wd] + ", " + d.getDayOfMonth() + " de " + MONTHS_FULL[d.getMonthValue() - 1];
        if (d.getYear() != LocalDate.now().getYear()) {
            s += " de " + d.getYear();
        }
        return s;
    }

    /** "hoje, 14:32" / "ontem, 09:10" / "28 dez" / "28 dez 2025". */
    public static String stamp(long ms, int day) {
        if (ms <= 0) {
            return "";
        }
        int t = today();
        if (day == t || day == t - 1) {
            return (day == t ? "hoje, " : "ontem, ") + TIME_FMT.format(new Date(ms));
        }
        LocalDate d = LocalDate.ofEpochDay(day);
        String s = d.getDayOfMonth() + " " + MONTHS_SHORT[d.getMonthValue() - 1];
        if (d.getYear() != LocalDate.now().getYear()) {
            s += " " + d.getYear();
        }
        return s;
    }

    public static String clock(long ms) {
        if (ms <= 0) {
            return "";
        }
        return TIME_FMT.format(new Date(ms));
    }

    // ------------------------------------------------------------------ JSON

    public static Integer optInt(JSONObject o, String key) {
        if (o == null || o.isNull(key)) {
            return null;
        }
        return o.optInt(key, 0);
    }

    public static boolean has(JSONObject o, String key) {
        return o != null && !o.isNull(key);
    }

    public static String plural(long n, String one, String many) {
        return n == 1 ? one : many;
    }
}
