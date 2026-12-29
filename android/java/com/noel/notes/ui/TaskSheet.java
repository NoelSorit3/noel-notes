package com.noel.notes.ui;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.noel.notes.MainActivity;
import com.noel.notes.R;
import com.noel.notes.core.NativeCore;

import org.json.JSONObject;

import java.time.LocalDate;
import java.util.Locale;

/** Folha de criação/edição de tarefa: título, detalhes, prioridade e prazo. */
public final class TaskSheet {

    private TaskSheet() {
    }

    public static Dialog open(final MainActivity act, JSONObject task) {
        final Context c = act;
        final long id = task == null ? 0L : task.optLong("id", 0L);
        final boolean editing = id > 0;
        final int[] priority = {task == null ? 1 : Math.max(0, Math.min(2, task.optInt("priority", 1)))};
        final Integer[] dueDay = {task == null ? null : Ui.optInt(task, "due_day")};

        final Dialog[] holder = new Dialog[1];
        final LinearLayout col = Sheets.content(c);
        Sheets.addHeader(c, col, editing ? "Editar tarefa" : "Nova tarefa",
                editing ? "ALTERAÇÕES SALVAS NA HORA" : "TAREFAS TAMBÉM CONTAM NO MAPA");

        final EditText titleEt = Sheets.field(c, "O que precisa ser feito?", task == null ? null : task.optString("title", ""), false, 300);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dpi(14);
        col.addView(titleEt, tlp);

        final EditText detailsEt = Sheets.field(c, "Detalhes (opcional)", task == null ? null : task.optString("details", ""), true, 4000);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dpi(10);
        col.addView(detailsEt, dlp);

        // ---------------------------------------------------------- prioridade
        col.addView(sectionLabel(c, "PRIORIDADE"));
        final LinearLayout prioRow = new LinearLayout(c);
        prioRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dpi(8);
        col.addView(prioRow, plp);

        final String[] prioLabels = {"Baixa", "Normal", "Alta"};
        final int[] prioColors = {Ui.INK2, Ui.CYAN, Ui.PINK};
        final TextView[] prioChips = new TextView[3];

        // ---------------------------------------------------------- prazo
        col.addView(sectionLabel(c, "PRAZO"));
        HorizontalScrollView dueScroll = new HorizontalScrollView(c);
        dueScroll.setHorizontalScrollBarEnabled(false);
        dueScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        final LinearLayout dueRow = new LinearLayout(c);
        dueRow.setOrientation(LinearLayout.HORIZONTAL);
        dueRow.setPadding(0, Ui.dpi(8), Ui.dpi(8), Ui.dpi(2));
        dueScroll.addView(dueRow, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(dueScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------------------------------------------------------- botões
        final GradientButton save = new GradientButton(c, editing ? "Salvar alterações" : "Adicionar tarefa");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dpi(50));
        slp.topMargin = Ui.dpi(20);

        if (editing) {
            TextView del = Sheets.secondaryButton(c, "Excluir", new Runnable() {
                @Override
                public void run() {
                    if (holder[0] != null) {
                        holder[0].dismiss();
                    }
                    act.deleteTask(id);
                }
            });
            ((TextView) del).setTextColor(Ui.DANGER);
            col.addView(Sheets.buttonRow(c, del, save), slp);
        } else {
            col.addView(save, slp);
        }

        final Runnable[] renderPriority = new Runnable[1];
        renderPriority[0] = new Runnable() {
            @Override
            public void run() {
                prioRow.removeAllViews();
                for (int i = 0; i < 3; i++) {
                    final int idx = i;
                    boolean on = priority[0] == i;
                    TextView chip = Ui.chip(c, (on ? "● " : "○ ") + prioLabels[i], on, prioColors[i]);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i > 0) {
                        lp.leftMargin = Ui.dpi(8);
                    }
                    prioRow.addView(chip, lp);
                    prioChips[i] = chip;
                    Ui.bindClick(chip, new Runnable() {
                        @Override
                        public void run() {
                            priority[0] = idx;
                            renderPriority[0].run();
                        }
                    });
                }
            }
        };

        final Runnable[] renderDue = new Runnable[1];
        renderDue[0] = new Runnable() {
            @Override
            public void run() {
                dueRow.removeAllViews();
                final int today = Ui.today();
                addDueChip(c, dueRow, "Sem prazo", dueDay[0] == null, Ui.INK2, new Runnable() {
                    @Override
                    public void run() {
                        dueDay[0] = null;
                        renderDue[0].run();
                    }
                }, 0);
                addDueChip(c, dueRow, "Hoje", dueDay[0] != null && dueDay[0] == today, Ui.CYAN, new Runnable() {
                    @Override
                    public void run() {
                        dueDay[0] = today;
                        renderDue[0].run();
                    }
                }, 8);
                addDueChip(c, dueRow, "Amanhã", dueDay[0] != null && dueDay[0] == today + 1, Ui.VIOLET, new Runnable() {
                    @Override
                    public void run() {
                        dueDay[0] = today + 1;
                        renderDue[0].run();
                    }
                }, 8);
                addDueChip(c, dueRow, "+7 dias", dueDay[0] != null && dueDay[0] == today + 7, Ui.VIOLET, new Runnable() {
                    @Override
                    public void run() {
                        dueDay[0] = today + 7;
                        renderDue[0].run();
                    }
                }, 8);
                boolean custom = dueDay[0] != null && dueDay[0] != today && dueDay[0] != today + 1 && dueDay[0] != today + 7;
                if (custom) {
                    addDueChip(c, dueRow, Ui.formatDayMedium(dueDay[0]), true, Ui.PINK, new Runnable() {
                        @Override
                        public void run() {
                            openPicker(c, dueDay[0], new Sheets.TextCallback() {
                                @Override
                                public void onText(String text) {
                                    if (!text.isEmpty()) {
                                        dueDay[0] = Integer.parseInt(text);
                                        renderDue[0].run();
                                    }
                                }
                            });
                        }
                    }, 8);
                }
                TextView pick = Ui.chip(c, "Escolher…", false, Ui.AMBER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.leftMargin = Ui.dpi(8);
                dueRow.addView(pick, lp);
                pick.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openPicker(c, dueDay[0], new Sheets.TextCallback() {
                            @Override
                            public void onText(String text) {
                                if (!text.isEmpty()) {
                                    dueDay[0] = Integer.parseInt(text);
                                    renderDue[0].run();
                                }
                            }
                        });
                    }
                });
            }
        };

        renderPriority[0].run();
        renderDue[0].run();

        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String t = titleEt.getText().toString().trim();
                if (t.isEmpty()) {
                    titleEt.setHint("Dê um título à tarefa");
                    titleEt.requestFocus();
                    return;
                }
                String det = detailsEt.getText().toString();
                long now = System.currentTimeMillis();
                Object dueArg = dueDay[0] == null ? JSONObject.NULL : dueDay[0];
                JSONObject args;
                if (editing) {
                    args = NativeCore.obj("now", now, "today", Ui.today(), "id", id,
                            "title", t, "details", det, "priority", priority[0], "due_day", dueArg);
                } else {
                    args = NativeCore.obj("now", now, "today", Ui.today(),
                            "title", t, "details", det, "priority", priority[0], "due_day", dueArg);
                }
                JSONObject r = act.call("tasks.save", args);
                if (!r.optBoolean("ok", false)) {
                    act.snack("Não foi possível salvar: " + r.optString("error", "erro"), null, null);
                    return;
                }
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
                boolean created = r.optBoolean("created", false);
                act.refreshAll();
                act.snack(created ? "Tarefa criada. +1 no mapa de atividades." : "Tarefa atualizada.", null, null);
            }
        });

        Dialog d = Sheets.present(c, col);
        holder[0] = d;
        if (!editing) {
            titleEt.requestFocus();
            if (d.getWindow() != null) {
                d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        }
        return d;
    }

    private static TextView sectionLabel(Context c, String text) {
        TextView tv = new TextView(c);
        tv.setText(text);
        Ui.tf(tv, 10f, Ui.INK3, Ui.MONO);
        tv.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dpi(18);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static void addDueChip(Context c, LinearLayout row, String label, boolean selected, int accent,
                                   final Runnable onClick, int leftMarginDp) {
        TextView chip = Ui.chip(c, label, selected, accent);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (leftMarginDp > 0) {
            lp.leftMargin = Ui.dpi(leftMarginDp);
        }
        row.addView(chip, lp);
        Ui.bindClick(chip, onClick);
    }

    /** Abre o seletor de data e devolve o epoch-day escolhido como texto. */
    private static void openPicker(Context c, Integer current, final Sheets.TextCallback cb) {
        LocalDate base = current == null ? LocalDate.now() : LocalDate.ofEpochDay(current);
        DatePickerDialog d = new DatePickerDialog(c, new DatePickerDialog.OnDateSetListener() {
            @Override
            public void onDateSet(DatePicker view, int year, int month, int dayOfMonth) {
                cb.onText(String.valueOf(Ui.epochDay(year, month + 1, dayOfMonth)));
            }
        }, base.getYear(), base.getMonthValue() - 1, base.getDayOfMonth());
        // o núcleo só aceita dias a partir de 1970-01-01 (epoch-day >= -1)
        d.getDatePicker().setMinDate(0L);
        d.show();
    }
}
