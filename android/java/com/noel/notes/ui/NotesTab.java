package com.noel.notes.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.noel.notes.MainActivity;
import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Aba Notas: cabeçalho fixo (título, busca, filtros) e lista virtualizada de cartões grandes. */
public class NotesTab extends LinearLayout implements NoteCardView.Listener {

    private final MainActivity act;
    private final ListView list;
    private final Fx3D.Roll roll;
    private final TextView subtitle;
    private final EditText search;
    private final GlassButton clearBtn;
    private final GlassButton sortBtn;
    private final LinearLayout chipsRow;
    private final NoteAdapter adapter = new NoteAdapter();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private JSONArray items = new JSONArray();
    private JSONArray tags = new JSONArray();
    private String query = "";
    private String filter = "all";
    private String tag = "";
    private String sort = "recent";
    private int total = 0;
    private int pinned = 0;
    private int shown = 0;
    private int activityToday = 0;
    private Runnable pendingSearch;
    private boolean scrollTopPending = false;

    public NotesTab(MainActivity act) {
        super(act);
        this.act = act;
        Context c = act;
        setOrientation(VERTICAL);

        LinearLayout header = new LinearLayout(c);
        header.setOrientation(VERTICAL);
        header.setPadding(Ui.dpi(18), Ui.dpi(14), Ui.dpi(18), Ui.dpi(4));

        LinearLayout top = new LinearLayout(c);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(VERTICAL);
        TextView h = new TextView(c);
        h.setText("Notas");
        Ui.tf(h, 31f, Ui.INK, Ui.BOLD);
        titles.addView(h);
        subtitle = new TextView(c);
        Ui.tf(subtitle, 10.5f, Ui.INK3, Ui.MONO);
        subtitle.setLetterSpacing(0.09f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dpi(4);
        titles.addView(subtitle, slp);
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sortBtn = new GlassButton(c, R.drawable.ic_sort, Ui.INK2, 42f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Ui.dpi(8);
        top.addView(sortBtn, blp);
        sortBtn.setContentDescription("Ordenar notas");
        Ui.bindClick(sortBtn, new Runnable() {
            @Override
            public void run() {
                cycleSort();
            }
        });

        GlassButton settingsBtn = new GlassButton(c, R.drawable.ic_sliders, Ui.INK2, 42f);
        LinearLayout.LayoutParams slp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp2.leftMargin = Ui.dpi(8);
        top.addView(settingsBtn, slp2);
        settingsBtn.setContentDescription("Ajustes");
        Ui.bindClick(settingsBtn, new Runnable() {
            @Override
            public void run() {
                act.showSettings();
            }
        });
        header.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // campo de busca em vidro
        LinearLayout searchBox = new LinearLayout(c);
        searchBox.setOrientation(HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackground(Ui.roundRect(16f, 0x14FFFFFF, 0x24FFFFFF, 1f));
        searchBox.setPadding(Ui.dpi(14), 0, Ui.dpi(6), 0);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dpi(50));
        sblp.topMargin = Ui.dpi(16);
        header.addView(searchBox, sblp);

        ImageView glass = new ImageView(c);
        glass.setImageDrawable(Ui.icon(c, R.drawable.ic_search, Ui.INK3));
        searchBox.addView(glass, new LinearLayout.LayoutParams(Ui.dpi(20), Ui.dpi(20)));

        search = new EditText(c);
        search.setBackground(null);
        search.setHint("Buscar notas, #tag…");
        search.setHintTextColor(Ui.INK3);
        search.setTextColor(Ui.INK);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.sp(15.5f));
        search.setTypeface(Ui.font(Ui.REGULAR));
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setIncludeFontPadding(false);
        search.setPadding(Ui.dpi(10), 0, Ui.dpi(6), 0);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        searchBox.addView(search, elp);

        clearBtn = new GlassButton(c, R.drawable.ic_close, Ui.INK2, 34f);
        clearBtn.setVisibility(GONE);
        clearBtn.setContentDescription("Limpar busca");
        searchBox.addView(clearBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.bindClick(clearBtn, new Runnable() {
            @Override
            public void run() {
                search.setText("");
            }
        });

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString();
                clearBtn.setVisibility(query.isEmpty() ? GONE : VISIBLE);
                scheduleSearch();
            }
        });
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    if (pendingSearch != null) {
                        handler.removeCallbacks(pendingSearch);
                    }
                    refreshTop();
                    return true;
                }
                return false;
            }
        });
        HorizontalScrollView chipsScroll = new HorizontalScrollView(c);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsScroll.setHorizontalFadingEdgeEnabled(true);
        chipsScroll.setFadingEdgeLength(Ui.dpi(22));
        chipsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        chipsRow = new LinearLayout(c);
        chipsRow.setOrientation(HORIZONTAL);
        chipsRow.setPadding(0, Ui.dpi(12), Ui.dpi(8), Ui.dpi(8));
        chipsScroll.addView(chipsRow, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        header.addView(chipsScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        list = new ListView(c);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dpi(2), 0, Ui.dpi(112));
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setAdapter(adapter);
        roll = Fx3D.Roll.onList(list);
        addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        renderChips();
    }

    private void scheduleSearch() {
        if (pendingSearch != null) {
            handler.removeCallbacks(pendingSearch);
        }
        pendingSearch = new Runnable() {
            @Override
            public void run() {
                refreshTop();
            }
        };
        handler.postDelayed(pendingSearch, 170);
    }

    private void cycleSort() {
        if ("recent".equals(sort)) {
            sort = "created";
            act.snack("Ordenação: mais recentes por criação", null, null);
        } else if ("created".equals(sort)) {
            sort = "alpha";
            act.snack("Ordenação: A–Z", null, null);
        } else {
            sort = "recent";
            act.snack("Ordenação: editadas por último", null, null);
        }
        refresh();
    }

    public void onShown() {
        refresh();
    }

    /** Reconsulta o núcleo mantendo a posição de rolagem. */
    public void refresh() {
        refreshInternal(false);
    }

    /** Reconsulta e volta ao topo (busca/filtro). */
    public void refreshTop() {
        refreshInternal(true);
    }

    private void refreshInternal(boolean toTop) {
        JSONObject args = NativeCore.obj(
                "today", Ui.today(),
                "query", query,
                "filter", filter,
                "tag", tag,
                "sort", sort);
        JSONObject r = act.call("notes.list", args);
        if (!r.optBoolean("ok", false)) {
            subtitle.setText(("ERRO · " + r.optString("error", "falha ao listar")).toUpperCase(new Locale("pt", "BR")));
            return;
        }
        JSONArray arr = r.optJSONArray("notes");
        items = arr == null ? new JSONArray() : arr;
        JSONArray tg = r.optJSONArray("tags");
        tags = tg == null ? new JSONArray() : tg;
        total = r.optInt("total", 0);
        pinned = r.optInt("pinned", 0);
        shown = r.optInt("shown", items.length());
        activityToday = r.optInt("activity_today", 0);

        renderHeader();
        renderChips();
        adapter.notifyDataSetChanged();
        if (toTop) {
            list.setSelection(0);
        }
        roll.request();
    }

    private void renderHeader() {
        StringBuilder sb = new StringBuilder();
        if (shown == total) {
            sb.append(total).append(' ').append(total == 1 ? "NOTA" : "NOTAS");
        } else {
            sb.append(shown).append(" DE ").append(total).append(total == 1 ? " NOTA" : " NOTAS");
        }
        if (pinned > 0) {
            sb.append(" · ").append(pinned).append(pinned == 1 ? " FIXADA" : " FIXADAS");
        }
        if ("created".equals(sort)) {
            sb.append(" · ORDEM: CRIAÇÃO");
        } else if ("alpha".equals(sort)) {
            sb.append(" · ORDEM: A–Z");
        }
        subtitle.setText(sb.toString().toUpperCase(new Locale("pt", "BR")));
    }

    private void renderChips() {
        Context c = getContext();
        chipsRow.removeAllViews();
        boolean allOn = "all".equals(filter);
        TextView all = Ui.chip(c, "Tudo", allOn, Ui.CYAN);
        Ui.bindClick(all, new Runnable() {
            @Override
            public void run() {
                if (!"all".equals(filter)) {
                    filter = "all";
                    tag = "";
                    refreshTop();
                }
            }
        });
        chipsRow.addView(all);

        TextView pin = Ui.chip(c, "Fixadas", "pinned".equals(filter), Ui.VIOLET);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = Ui.dpi(8);
        chipsRow.addView(pin, plp);
        Ui.bindClick(pin, new Runnable() {
            @Override
            public void run() {
                filter = "pinned".equals(filter) ? "all" : "pinned";
                tag = "";
                refreshTop();
            }
        });

        for (int i = 0; i < tags.length(); i++) {
            final JSONObject t = tags.optJSONObject(i);
            if (t == null) {
                continue;
            }
            final String name = t.optString("name", "");
            int count = t.optInt("count", 0);
            if (name.isEmpty()) {
                continue;
            }
            boolean on = "tag".equals(filter) && tag.equalsIgnoreCase(name);
            TextView chip = Ui.chip(c, "#" + name + " " + count, on, Ui.accentFor(name.hashCode()));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = Ui.dpi(8);
            chipsRow.addView(chip, lp);
            Ui.bindClick(chip, new Runnable() {
                @Override
                public void run() {
                    if ("tag".equals(filter) && tag.equalsIgnoreCase(name)) {
                        filter = "all";
                        tag = "";
                    } else {
                        filter = "tag";
                        tag = name;
                    }
                    refreshTop();
                }
            });
        }
    }

    // ------------------------------------------------------------ cartões

    @Override
    public void onOpen(long id) {
        act.openEditor(id);
    }

    @Override
    public void onMenu(JSONObject card) {
        act.noteMenu(card);
    }

    private View buildEmpty(Context c) {
        FrameLayout wrap = new FrameLayout(c);
        wrap.setClipChildren(false);
        wrap.setPadding(Ui.dpi(16), Ui.dpi(20), Ui.dpi(16), Ui.dpi(16));
        GlassCardView card = new GlassCardView(c);
        card.setAccent(Ui.CYAN);
        card.setTilt(true);
        card.setPadding(Ui.dpi(22), Ui.dpi(22), Ui.dpi(22), Ui.dpi(22));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        TextView t = new TextView(c);
        TextView m = new TextView(c);
        if (total == 0) {
            t.setText("Nenhuma nota ainda");
            m.setText("Toque no botão flutuante para escrever a primeira. Cada nota criada e cada dia com edição somam no mapa de atividades.");
        } else {
            t.setText("Nada encontrado");
            m.setText("Nenhuma nota combina com a busca ou o filtro atual. Toque em Tudo para limpar os filtros.");
        }
        Ui.tf(t, 18f, Ui.INK, Ui.MEDIUM);
        Ui.tf(m, 14.5f, Ui.INK2, Ui.REGULAR);
        m.setLineSpacing(Ui.dp(4), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dpi(8);
        col.addView(t);
        col.addView(m, mlp);
        card.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrap.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private final class NoteAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return Math.max(1, items.length());
        }

        @Override
        public Object getItem(int position) {
            return null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return items.length() == 0 ? 1 : 0;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            return items.length() > 0;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Context c = parent.getContext();
            if (items.length() == 0) {
                if (convertView != null && convertView.getTag() != null && Boolean.TRUE.equals(convertView.getTag())) {
                    return convertView;
                }
                View empty = buildEmpty(c);
                empty.setTag(Boolean.TRUE);
                return empty;
            }
            FrameLayout wrap;
            NoteCardView card;
            if (convertView != null && convertView.getTag() instanceof NoteCardView) {
                wrap = (FrameLayout) convertView;
                card = (NoteCardView) convertView.getTag();
            } else {
                wrap = new FrameLayout(c);
                wrap.setClipChildren(false);
                wrap.setPadding(Ui.dpi(16), Ui.dpi(7), Ui.dpi(16), Ui.dpi(7));
                card = new NoteCardView(c);
                wrap.addView(card, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                wrap.setTag(card);
            }
            JSONObject o = items.optJSONObject(position);
            if (o != null) {
                card.bind(o, act.discreet(), NotesTab.this);
                if (position < 8) {
                    Fx3D.enter(card, card.fxKey(), position);
                }
            }
            return wrap;
        }
    }
}
