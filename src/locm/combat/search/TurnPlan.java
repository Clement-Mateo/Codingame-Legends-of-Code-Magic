package locm.combat.search;

import java.util.List;
import locm.combat.action.Action;
import locm.combat.evaluation.CombatScore;
import locm.model.GameState;

/** Séquence émise pour un demi-tour et état obtenu si on s'arrête après sa dernière action. */
public record TurnPlan(GameState end, List<Action> actions, CombatScore score, PlanFamily family) {
    public TurnPlan(GameState end, List<Action> actions, CombatScore score) {
        this(end, actions, score, PlanFamily.GENERAL);
    }
}
