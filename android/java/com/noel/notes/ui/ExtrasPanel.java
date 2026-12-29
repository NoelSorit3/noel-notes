package com.noel.notes.ui;

import android.view.View;

/** Painel interno da gaveta lateral: DNS, scanner, estudos, histórico ou quadros. */
public interface ExtrasPanel {

    View view();

    /** O painel passou a ser o visível (dados frescos, foco). */
    void onShow();

    /** O painel vai sair de cena (fechou a gaveta ou voltou para a home): encerre sessões e timers. */
    void onHide();

    /** Botão voltar: true se consumiu (sub-tela), false para a gaveta fechar. */
    boolean onBack();
}
