package locm.io;

import java.util.List;
import java.util.StringJoiner;
import locm.combat.evaluation.CombatScore;
import locm.combat.rules.HealthRules;
import locm.combat.search.BattleDecision;
import locm.combat.search.CombatPlanner;
import locm.combat.search.PlanAssessment;
import locm.combat.search.ScenarioResult;
import locm.combat.search.SearchLine;
import locm.draft.DraftChoice;
import locm.draft.DraftScore;
import locm.model.Ability;
import locm.model.CardDefinition;
import locm.model.CreatureState;
import locm.model.GameState;
import locm.model.PlayerState;

/** Diagnostics courts sur stderr : stdout reste réservé au protocole du jeu. */
public final class BotDiagnostics {
    private static final int MAX_REJECTED_LINES = 3;
    private final ActionFormatter formatter = new ActionFormatter();
    private final HealthRules healthRules = new HealthRules();

    public void draft(int pick, List<CardDefinition> offer, DraftChoice choice) {
        StringBuilder message = new StringBuilder("[draft ").append(pick).append("] ");
        for (int i = 0; i < choice.scores().size(); i++) {
            CardDefinition card = offer.get(i);
            DraftScore score = choice.scores().get(i);
            if (i != 0) {
                message.append(" | ");
            }
            message.append(i == choice.index() ? "*" : "").append(i).append(" #").append(card.number())
                    .append(' ').append(card.type()).append('/').append(card.cost())
                    .append(" total=").append(round(score.total())).append(" [base=").append(round(score.base()))
                    .append(" cap=").append(round(score.abilities())).append(" courbe=").append(round(score.curve()))
                    .append(" deck=").append(round(score.balance())).append(" souplesse=")
                    .append(round(score.flexibility())).append(']');
        }
        if (choice.scores().size() < offer.size()) {
            message.append(" | chrono");
        }
        System.err.println(message);
    }

    public void battle(GameState state, BattleDecision decision, String commands, long responseMicros) {
        GameState after = decision.chosen().plan().end();
        var cuts = decision.truncations();
        long checked = decision.comparisons().stream().filter(plan -> !plan.lethalInconclusive()).count();
        System.err.println("[combat " + (state.ply() / 2 + 1) + "] profondeur=" + decision.depth()
                + "/" + CombatPlanner.MAX_DEPTH + " états=" + decision.nodes() + " temps="
                + decision.elapsedMillis() + "ms" + (decision.cutoff().isEmpty() ? "" : " arrêt=" + decision.cutoff())
                + " tours tronqués=" + decision.truncatedTurns()
                + " [quota_local=" + cuts.localQuota() + " phase=" + cuts.phaseDeadline()
                + " chrono_global=" + cuts.globalTime() + " quota_global=" + cuts.globalQuota() + "]"
                + " envoi=" + responseMicros + "us"
                + " letal_visible_verifie=" + checked + "/" + decision.comparisons().size()
                + (decision.hiddenComparison().isEmpty() ? "" : " main_cachee=" + decision.hiddenComparison())
                + " finalistes=" + decision.comparisons().size()
                + " profondeur3=" + decision.comparisons().stream().filter(plan -> plan.depth() == 3).count()
                + " famille=" + decision.chosen().plan().family()
                + " mana=" + state.ally().mana + " PV=" + state.ally().health + "/" + state.enemy().health
                + " plateau=" + state.ally().board.size() + "/" + state.enemy().board.size()
                + " → " + after.ally().board.size() + "/" + after.enemy().board.size()
                + " PV simulés=" + after.ally().health + "/" + after.enemy().health
                + " " + score(decision.chosen().score()) + " | " + commands);
        // État compact avant la première action. Les identifiants du plateau, le mana et la
        // pioche suffisent pour reconstruire les échanges et la fatigue sans la graine du match.
        System.err.println("[entrée] nous " + resources(state.ally()) + " main=" + hand(state.ally())
                + " plateau=" + board(state.ally()) + " | adversaire " + resources(state.enemy())
                + " main=" + state.enemy().handSize() + " plateau=" + board(state.enemy()));
        if (after.winner() < 0 && healthRules.healthAfterDraw(after.enemy(), after.ply() + 1) == 0) {
            System.err.println("[combat] Victoire par fatigue prévue avant la première action adverse.");
        } else if (after.winner() < 0 && !after.enemy().hasGuard()) {
            // Ces dégâts étaient encore disponibles à la fin du plan. Les afficher permet de
            // vérifier si la réponse projetée justifiait vraiment de laisser une attaque de côté.
            int unusedDamage = 0;
            for (CreatureState creature : after.ally().board) {
                if (creature.ready()) {
                    unusedDamage += creature.attack();
                }
            }
            if (unusedDamage > 0) {
                System.err.println("[combat] Dégâts directs laissés disponibles : " + unusedDamage);
            }
        }

        int count = Math.min(MAX_REJECTED_LINES + 1, decision.comparisons().size());
        for (int i = 0; i < count; i++) {
            describeAssessment(i + 1, decision.comparisons().get(i),
                    decision.hiddenComparison().startsWith("comparee"));
        }
    }

    private void describeAssessment(int rank, PlanAssessment assessment, boolean hiddenRanking) {
        StringBuilder detail = new StringBuilder("[score ").append(rank).append("] profondeur=")
                .append(assessment.depth()).append(" letal_visible=")
                .append(assessment.firstReplyLethal() ? "trouve"
                        : assessment.lethalInconclusive() ? "incomplet" : "ecarte")
                .append(" classement=").append(assessment.scenarios().size() > 1 ? "ajuste"
                        : hiddenRanking ? "hors_selection" : "visible")
                .append(" plateau_fin_du_coup=").append(assessment.plan().score().board());
        if (!assessment.scenarios().isEmpty()) {
            detail.append(" pv_apres_attaques_plateau=").append(assessment.faceHealth())
                    .append(" securite=").append(assessment.score().safety())
                    .append(" plateau_riposte=").append(assessment.visibleReply().board())
                    .append(" plateau_projection=").append(assessment.scenarios().get(0).line().score().board())
                    .append(" penalite=").append(assessment.boardPenalty())
                    .append(" plateau_visible=").append(assessment.visibleBoard())
                    .append(" ajustement_main_cachee=").append(assessment.score().board() - assessment.visibleBoard());
        }
        detail.append(" plateau_final=").append(assessment.score().board())
                .append(" | ").append(assessment.plan().family())
                .append(" ").append(formatter.battle(assessment.plan().actions()));
        System.err.println(detail);
        // Montrer une ligne par hypothèse suffit pour identifier la menace qui a orienté le plan.
        // Les identifiants négatifs autres que -1 sont réservés aux cartes hypothétiques.
        for (ScenarioResult scenario : assessment.scenarios()) {
            StringBuilder message = new StringBuilder("[projection ").append(scenario.scenario().label()).append(" ").append(rank).append("] ");
            if (!scenario.scenario().enemyHand().isEmpty()) {
                message.append("main hypothétique=").append(guessedHand(scenario.scenario().enemyHand())).append(" | ");
            }
            GameState previous = scenario.line().turn().end();
            for (SearchLine line = scenario.line().continuation(); line != null; line = line.continuation()) {
                GameState end = line.turn().end();
                var cards = scenario.scenario().drawsForNext(previous);
                int drawn = previous.defender().deck - end.actor().deck;
                if (drawn > 0 && !cards.isEmpty()) {
                    message.append("pioche=").append(guessedCards(cards, Math.min(drawn, cards.size()),
                            -1000 - end.ply() * 16)).append(' ');
                }
                message.append(end.active() == 0 ? "nous " : "adversaire ")
                        .append(formatter.battle(line.turn().actions())).append(" PV=")
                        .append(end.ally().health).append('/').append(end.enemy().health).append(" | ");
                previous = end;
            }
            message.append(score(scenario.line().score()));
            System.err.println(message);
        }
    }

    private String resources(PlayerState side) {
        return "PV=" + side.health + " mana=" + side.mana + "/" + side.maxMana
                + " deck=" + side.deck + " rune=" + side.rune + " pioche=" + side.nextDraw;
    }

    private String hand(PlayerState side) {
        StringJoiner summary = new StringJoiner(",", "[", "]");
        for (var instance : side.hand) {
            var card = instance.definition();
            summary.add(instance.id() + ":#" + card.number() + "/" + card.cost());
        }
        return summary.toString();
    }

    private String board(PlayerState side) {
        StringJoiner summary = new StringJoiner(",", "[", "]");
        for (var card : side.board) {
            summary.add(card.id() + ":" + card.attack() + "/" + card.defense() + Ability.format(card.abilities()));
        }
        return summary.toString();
    }

    private String guessedHand(List<CardDefinition> cards) {
        return guessedCards(cards, cards.size(), -100);
    }

    private String guessedCards(List<CardDefinition> cards, int count, int firstId) {
        StringJoiner summary = new StringJoiner(",", "[", "]");
        for (int i = 0; i < count; i++) {
            summary.add((firstId - i) + ":#" + cards.get(i).number());
        }
        return summary.toString();
    }

    private String score(CombatScore score) {
        return "issue=" + score.outcome() + " priorité_fin=" + score.endPriority() + " sécurité=" + score.safety()
                + " plateau=" + score.board() + " pression+ressources=" + score.pressure();
    }

    private double round(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
