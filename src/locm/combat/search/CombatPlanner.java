package locm.combat.search;

import java.util.ArrayList;
import java.util.List;
import locm.combat.action.Action;
import locm.combat.action.ActionType;
import locm.combat.evaluation.CombatScore;
import locm.combat.rules.ActionSimulator;
import locm.combat.rules.TurnTransition;
import locm.draft.DraftState;
import locm.model.Ability;
import locm.model.CardType;
import locm.model.CreatureState;
import locm.model.GameState;
import locm.model.PlayerState;

/**
 * Recherche alternée : nous maximisons la position, l'adversaire la minimise. La profondeur maximale
 * inclut le tour actuel, sa réponse, notre prochain tour et sa seconde réponse. Chaque nœud représente
 * un tour complet, dont les actions ont déjà été vérifiées et simulées dans l'ordre.
 */
public final class CombatPlanner {
    public static final int MAX_DEPTH = 4;
    private final TurnSearch turnSearch = new TurnSearch();
    private final TurnTransition turns = new TurnTransition();
    private final OpponentModel hidden = new OpponentModel();
    private final ActionSimulator simulator = new ActionSimulator();

    public BattleDecision choose(GameState position, DraftState draft, SearchBudget budget) {
        // Les victoires directes et les plans simples sont disponibles avant de simuler l'adversaire.
        // Un délai expiré laisse donc une ligne du tour courant que l'on peut encore envoyer au jeu.
        List<TurnPlan> plans = turnSearch.find(position, 7, 5, budget, 1_400, true);
        List<PlanAssessment> completed = new ArrayList<>();
        for (TurnPlan plan : plans) {
            completed.add(new PlanAssessment(plan, plan.score(), List.of(), List.of(), false, plan.score()));
        }
        int completedDepth = 1;
        if (plans.get(0).end().winner() == 0 || budget.expired()) {
            return decision(completed, completedDepth, budget);
        }

        // Le scénario visible mesure ce que l'adversaire peut faire avec son plateau seul.
        // Le second couple les pioches alliées et les cartes adverses plausibles sur tout l'horizon.
        List<HiddenScenario> scenarios = draft.picks() == 0 ? List.of(hidden.visible(position))
                : List.of(hidden.visible(position), hidden.sampled(position, draft));
        List<HiddenScenario> counterScenarios = hidden.counters(position, draft);
        List<List<SearchNode>> roots = new ArrayList<>();
        List<Integer> actionCosts = new ArrayList<>();
        for (TurnPlan plan : plans) {
            actionCosts.add(tacticalCost(position, plan));
            List<SearchNode> alternatives = new ArrayList<>();
            for (HiddenScenario scenario : scenarios) {
                GameState prepared = scenario.prepare(plan.end());
                alternatives.add(new SearchNode(new TurnPlan(prepared, plan.actions(), plan.score(), plan.family())));
            }
            roots.add(alternatives);
        }

        // On ne compare des plans qu'à profondeur égale. En cas de dépassement pendant une passe,
        // le classement de la dernière passe intégrale reste utilisable.
        List<List<CounterCheck>> counterCache = new ArrayList<>();
        for (int depth = 2; depth <= MAX_DEPTH && !budget.expired(); depth++) {
            List<PlanAssessment> evaluated = new ArrayList<>();
            for (int i = 0; i < plans.size(); i++) {
                TurnPlan plan = plans.get(i);
                if (depth == 2) {
                    counterCache.add(checkCounters(plan, counterScenarios, budget));
                }
                PlanAssessment assessment = assess(plan, roots.get(i), scenarios, counterCache.get(i), depth, budget,
                        actionCosts.get(i));
                if (assessment == null) {
                    break;
                }
                evaluated.add(assessment);
            }
            if (evaluated.size() != plans.size()) {
                break;
            }
            // Une mort constatée sur la première riposte doit passer devant une promesse
            // de développement à long terme. Le détail du scénario reste dans le diagnostic.
            evaluated.sort((first, second) -> {
                int immediate = Boolean.compare(first.firstReplyLethal(), second.firstReplyLethal());
                if (immediate != 0) {
                    return immediate;
                }
                int projected = second.score().compareTo(first.score());
                if (projected != 0) {
                    return projected;
                }
                int visible = second.visibleReply().compareTo(first.visibleReply());
                return visible != 0 ? visible : second.plan().score().compareTo(first.plan().score());
            });
            completed = evaluated;
            completedDepth = depth;
        }
        return decision(completed, completedDepth, budget);
    }

    private BattleDecision decision(List<PlanAssessment> assessments, int depth, SearchBudget budget) {
        return new BattleDecision(assessments.get(0), List.copyOf(assessments),
                depth, budget.nodes(), budget.truncatedTurns(), budget.elapsedMillis(), budget.cutoff());
    }

    private List<CounterCheck> checkCounters(TurnPlan plan, List<HiddenScenario> scenarios, SearchBudget budget) {
        List<CounterCheck> results = new ArrayList<>();
        if (plan.score().outcome() != 0) {
            return results;
        }
        for (HiddenScenario scenario : scenarios) {
            if (budget.expired()) {
                return results;
            }
            GameState prepared = scenario.prepare(plan.end());
            GameState response = turns.next(prepared, scenario.drawsForNext(prepared));
            TurnPlan reply = turnSearch.find(response, 2, 1, budget, 64).get(0);
            results.add(new CounterCheck(scenario.label(), reply));
        }
        return List.copyOf(results);
    }

    private PlanAssessment assess(TurnPlan plan, List<SearchNode> roots, List<HiddenScenario> scenarios,
                                  List<CounterCheck> counters, int depth, SearchBudget budget, int actionCost) {
        List<ScenarioResult> details = new ArrayList<>();
        CombatScore worst = null;
        int firstBoard = Integer.MAX_VALUE;
        CombatScore visibleReply = plan.score();
        // Le pire résultat à l'horizon et le risque de mourir à la première riposte sont suivis séparément.
        CombatScore firstLoss = null;
        for (int i = 0; i < scenarios.size(); i++) {
            HiddenScenario scenario = scenarios.get(i);
            SearchLine line = explore(roots.get(i), scenario, depth - 1, budget);
            if (line == null) {
                return null;
            }
            details.add(new ScenarioResult(scenario, line));
            if (worst == null || line.score().compareTo(worst) < 0) {
                worst = line.score();
            }
            // Les réponses disponibles au premier niveau sont examinées même si une autre
            // branche se révèle pire à long terme. Ce résultat reste vérifiable dans la trace.
            if (roots.get(i).replies != null) {
                if (i == 0) {
                    // Le premier scénario contient uniquement les cartes observées.
                    visibleReply = roots.get(i).replies.get(0).plan.score();
                }
                for (SearchNode reply : roots.get(i).replies) {
                    firstBoard = Math.min(firstBoard, reply.plan.score().board());
                    firstLoss = immediateLoss(firstLoss, reply.plan);
                }
            }
        }
        for (CounterCheck counter : counters) {
            firstLoss = immediateLoss(firstLoss, counter.reply());
            if (counter.reply().score().outcome() == 0) {
                firstBoard = Math.min(firstBoard, counter.reply().score().board());
            }
        }
        if (firstLoss != null) {
            worst = firstLoss;
        } else if (worst.outcome() == 0) {
            int immediateBoard = firstBoard == Integer.MAX_VALUE ? plan.score().board() : firstBoard;
            // Un retrait déjà réalisé garde sa valeur même si un scénario optimiste permet
            // de le reporter. On donne également du poids aux créatures qui restent après la riposte.
            int visibleBoard = visibleReply.outcome() == 0 ? visibleReply.board() : plan.score().board();
            int board = (2 * plan.score().board() + 2 * visibleBoard + immediateBoard + 2 * worst.board()) / 7;
            // La sécurité et la pression gardent les valeurs du scénario le moins favorable.
            // Le plateau combine plusieurs moments pour donner du poids aux échanges déjà réalisés.
            worst = new CombatScore(0, 0, worst.safety(), board - actionCost, worst.pressure());
        }
        return new PlanAssessment(plan, worst, List.copyOf(details), counters, firstLoss != null, visibleReply);
    }

    private int tacticalCost(GameState position, TurnPlan plan) {
        int cost = 0;
        GameState current = position;
        boolean develops = plan.actions().stream().anyMatch(action -> action.type() == ActionType.SUMMON);
        for (Action action : plan.actions()) {
            if (action.type() == ActionType.USE && action.target() != Action.HERO) {
                var item = current.actor().card(action.source()).definition();
                var target = (item.type() == CardType.GREEN ? current.actor() : current.defender())
                        .creature(action.target());
                PlayerState actor = current.actor();
                boolean canDevelop = actor.board.size() < PlayerState.BOARD_LIMIT
                        && actor.hand.stream().anyMatch(card -> card.definition().type() == CardType.CREATURE
                            && card.definition().cost() <= actor.mana);
                if (item.defense() <= -8 && item.has(Ability.WARD)
                        && (canDevelop || canTrade(current, target))) {
                    // Réserver un retrait universel pour une cible difficile à enlever autrement.
                    boolean cheap = target.cost() >= 0 && target.cost() < 6;
                    boolean wounded = target.defense() < target.printedDefense();
                    if (cheap || wounded) {
                        cost += cheap && wounded ? 24 : 18;
                    }
                } else if (item.type() == CardType.RED && item.defense() < 0 && !develops && canDevelop
                        && current.actor().health >= 20 && target.attack() <= 2
                        && !target.has(Ability.LETHAL) && !target.has(Ability.DRAIN)) {
                    // Face à une menace lente, dépenser le mana en développement préserve le retrait.
                    cost += 6;
                }
            }
            if (action.type() == ActionType.ATTACK && action.target() != Action.HERO
                    && current.actor().board.size() < PlayerState.BOARD_LIMIT) {
                var attacker = current.actor().creature(action.source());
                var target = current.defender().creature(action.target());
                // Le coût porte sur un attaquant perdu qui ne fait que blesser une cible encore en vie.
                // Casser Ward, profiter de Drain ou de la Percée, ou finir la cible restent des gains utiles.
                boolean dies = !attacker.has(Ability.WARD) && target.attack() > 0
                        && (target.has(Ability.LETHAL) || target.attack() >= attacker.defense());
                if (dies && !target.has(Ability.WARD) && !attacker.has(Ability.DRAIN)
                        && plan.end().enemy().board.stream().anyMatch(survivor -> survivor.id() == target.id())) {
                    cost += Math.min(8, attacker.attack() + attacker.defense() + 1);
                }
            }
            current = simulator.apply(current, action);
        }
        return cost;
    }

    private boolean canTrade(GameState state, CreatureState target) {
        if (target.has(Ability.WARD) || (!target.has(Ability.GUARD)
                && state.defender().board.stream().anyMatch(creature -> creature.has(Ability.GUARD)))) {
            return false;
        }
        return state.actor().board.stream().anyMatch(creature -> creature.ready() && creature.attack() > 0
                && (creature.attack() >= target.defense() || creature.has(Ability.LETHAL)));
    }

    private CombatScore immediateLoss(CombatScore previous, TurnPlan response) {
        CombatScore score = response.score();
        if (score.outcome() < 0 && (previous == null || score.compareTo(previous) < 0)) {
            return score;
        }
        return previous;
    }

    private SearchLine explore(SearchNode node, HiddenScenario scenario, int remaining, SearchBudget budget) {
        if (budget.expired()) {
            return null;
        }
        TurnPlan current = node.plan;
        if (remaining == 0 || current.end().winner() >= 0) {
            return new SearchLine(current.score(), current, null);
        }

        if (node.replies == null) {
            GameState next = turns.next(current.end(), scenario.drawsForNext(current.end()));
            // Une pioche de fatigue peut terminer la partie avant la première action du tour.
            // TurnSearch représente alors le résultat par une séquence vide avec score terminal.
            List<TurnPlan> replies = turnSearch.find(next, 3, 2, budget, 165);
            if (budget.expired()) {
                return null;
            }
            node.replies = new ArrayList<>();
            for (TurnPlan reply : replies) {
                node.replies.add(new SearchNode(reply));
            }
        }

        // Le joueur actif sur les enfants est l'autre joueur. On choisit donc le pire enfant
        // pour nous après un tour allié, et le meilleur après un tour adverse.
        SearchLine selected = null;
        boolean maximize = current.end().active() == 1;
        for (SearchNode reply : node.replies) {
            SearchLine line = explore(reply, scenario, remaining - 1, budget);
            if (line == null) {
                return null;
            }
            if (selected == null || better(line.score(), selected.score(), maximize)) {
                selected = line;
            }
        }
        return new SearchLine(selected.score(), current, selected);
    }

    private boolean better(CombatScore candidate, CombatScore previous, boolean maximize) {
        int order = candidate.compareTo(previous);
        return maximize ? order > 0 : order < 0;
    }
}
