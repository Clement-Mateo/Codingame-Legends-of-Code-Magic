package locm;

import java.io.IOException;
import locm.combat.search.BattleDecision;
import locm.combat.search.CombatPlanner;
import locm.combat.search.SearchBudget;
import locm.draft.DraftChoice;
import locm.draft.DraftState;
import locm.draft.DraftStrategy;
import locm.io.ActionFormatter;
import locm.io.BotDiagnostics;
import locm.io.ParsedTurn;
import locm.io.TurnInput;
import locm.io.TurnParser;

/** Point d'entrée. L'état du draft dure toute la partie, et chaque tour de combat repart de l'entrée réelle. */
public final class Player {
    private static final int FIRST_TURN_MILLIS = 850;
    private static final int TURN_MILLIS = 90;

    public static void main(String[] args) throws IOException {
        TurnInput input = new TurnInput();
        TurnParser parser = new TurnParser();
        DraftState deck = new DraftState();
        DraftStrategy draft = new DraftStrategy();
        CombatPlanner combat = new CombatPlanner();
        ActionFormatter formatter = new ActionFormatter();
        BotDiagnostics diagnostics = new BotDiagnostics();

        while (input.startTurn()) {
            long start = System.nanoTime();
            ParsedTurn turn = parser.read(input);
            if (turn.isDraft()) {
                int milliseconds = deck.picks() == 0 ? FIRST_TURN_MILLIS : TURN_MILLIS;
                DraftChoice choice = draft.choose(turn.offer(), deck, start + milliseconds * 1_000_000L);
                System.out.println("PICK " + choice.index());
                diagnostics.draft(deck.picks(), turn.offer(), choice);
                continue;
            }

            // Le jeu accorde davantage de temps au premier tour de bataille. On s'en sert pour
            // absorber le démarrage de la JVM. Ensuite, on garde une marge sous les 100 ms.
            // La main visible et les cartes jouées alimentent les hypothèses de pioche et de main adverse.
            deck.observe(turn.battle().ally().hand, turn.enemyPlayed());
            int milliseconds = turn.battle().ply() < 2 ? FIRST_TURN_MILLIS : TURN_MILLIS;
            SearchBudget budget = new SearchBudget(start, milliseconds);
            BattleDecision decision = combat.choose(turn.battle(), deck, budget);
            String commands = formatter.battle(decision.chosen().plan().actions());
            // Envoyer le coup avant de rédiger les diagnostics sur stderr préserve le délai de réponse.
            System.out.println(commands);
            System.out.flush();
            long responseMicros = (System.nanoTime() - start) / 1_000;
            diagnostics.battle(turn.battle(), decision, commands, responseMicros);
        }
    }
}
