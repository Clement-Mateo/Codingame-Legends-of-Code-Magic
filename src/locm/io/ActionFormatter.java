package locm.io;

import java.util.List;
import java.util.StringJoiner;
import locm.combat.action.Action;
import locm.combat.action.ActionType;

/** Seul cet adaptateur connaît la syntaxe textuelle des commandes. */
public final class ActionFormatter {
    public String battle(List<Action> actions) {
        if (actions.isEmpty()) {
            return "PASS";
        }
        StringJoiner output = new StringJoiner(";");
        for (Action action : actions) {
            output.add(action.type() + " " + action.source()
                    + (action.type() == ActionType.SUMMON ? "" : " " + action.target()));
        }
        return output.toString();
    }
}
