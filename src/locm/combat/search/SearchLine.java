package locm.combat.search;

import locm.combat.evaluation.CombatScore;

/** Variante retenue sous une hypothèse. Seules les actions du premier plan sont envoyées au jeu. */
public record SearchLine(CombatScore score, TurnPlan turn, SearchLine continuation) {
}
