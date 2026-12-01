import java.util.List;
import locm.combat.action.Action;
import locm.combat.action.ActionType;
import locm.combat.evaluation.PositionEvaluator;
import locm.combat.evaluation.ThreatEvaluator;
import locm.combat.rules.ActionSimulator;
import locm.combat.rules.HealthRules;
import locm.combat.rules.LegalActionGenerator;
import locm.combat.rules.TurnTransition;
import locm.combat.search.CombatPlanner;
import locm.combat.search.OpponentModel;
import locm.combat.search.PlanFamily;
import locm.combat.search.SearchBudget;
import locm.combat.search.TurnSearch;
import locm.draft.DraftEvaluator;
import locm.draft.DraftState;
import locm.draft.DraftStrategy;
import locm.model.Ability;
import locm.model.CardDefinition;
import locm.model.CardInstance;
import locm.model.CardType;
import locm.model.CreatureState;
import locm.model.GameState;
import locm.model.PlayerState;

/** Cas reproductibles pour vérifier les interactions qui peuvent fausser tout un arbre de recherche. */
public final class RegressionChecks {
    private static final LegalActionGenerator LEGAL = new LegalActionGenerator();
    private static final ActionSimulator SIMULATOR = new ActionSimulator();

    public static void main(String[] args) {
        draftIndex();
        draftCanStopAtDeadline();
        wardAndDuplicate();
        itemsAndCharge();
        manaAndFatigue();
        immediateWin();
        delayedLoss();
        nonLethalFaceDamage();
        fatigueWinFromRune();
        fatigueWithFullHand();
        breakthroughAfterBuff();
        symmetricBuffLethal();
        removeThreatWithCharge();
        keepGuardCandidate();
        expensiveDuplicateDraft();
        keepSituationalItem();
        useItemForLethal();
        useItemForSurvival();
        blockedAttackAbilities();
        breakthroughTargetQuality();
        preserveSmallCharge();
        contextualGuardAndLethal();
        avoidOneWayTrade();
        keepSuppressionForBetterTarget();
        reserveDecimate();
        considerAxeBeforeSacrificingTroll();
        preferDevelopmentAgainstSlowGuard();
        discountFragileSummonAgainstBreakthrough();
        developTrollAndKeepDecimate();
        threatThroughGuards();
        runePressureOnlyWithSmallHand();
        mirrorAccountsForRevealedCards();
        draftCapsRemovalDamage();
        reserveDecimateAgainstCheapTargets();
        finalRankingKeepsSeveralStrategies();
        preserveDefenseInCompletedTrade();
        reserveGreenUntilItSavesCreature();
        buffZeroAttackChargeForLethal();
        draftRewardsTacticalCardsAndPairs();
        reserveItemForUndrawnPartner();
        drainDependsOnNextAttack();
        preserveDrainWhenTrading();
        powerfulAttackAbilityTargets();
        reserveLethalAtTurnFive();
        bonusDrawReservesHandSpace();
        durableSummonAtTurnFour();
        splitDevelopmentAtTurnEight();
        prioritizeNeutralizingAttack();
        discountLethalSummonAgainstSmallCreatures();
        keepChargeWhenOrdinarySummonIsAvailable();
        tradeWithSmallerLethalAndAttackHero();
        replayLethalSpendsSmallerAttacker();
        replayChargePopsWard();
        finishTurnWhenSearchTimesOut();
        wardValueDependsOnTheExchange();
        distinguishSearchCutoffs();
        rankOnlyPlansWithSharedHiddenScenario();
        keepIdleFreeChargesForLater();
        considerFreeChargeTrades();
        clearGuardBeforeUsingChargeOnWard();
        spendOneSpareChargeOnLargeWard();
        respectProjectedDamageToHero();
        reserveSmallAttackerAfterOpeningGuard();
        System.out.println("57 vérifications de régression réussies.");
    }

    private static void reserveSmallAttackerAfterOpeningGuard() {
        GameState position = state(15, 25, 0);
        position.ally().addCreature(creature(6, 9, 1, ""));
        position.ally().addCreature(creature(18, 2, 5, "G"));
        position.enemy().addCreature(creature(25, 1, 2, ""));
        position.enemy().addCreature(creature(27, 1, 6, "G"));
        position.enemy().addCreature(creature(29, 4, 4, "B"));
        var next = new TurnTransition();
        var search = new TurnSearch();
        var reply = search.cheapKnockout(next.next(position, List.of()), new SearchBudget(System.nanoTime(), 500));
        check(reply != null && reply.actions().containsAll(List.of(
                        Action.attack(27, 18), Action.attack(29, 18), Action.attack(25, 6))),
                "ouvrir le garde avec 27 et 29 pour garder 25 disponible contre la 9/1");
        var decision = new CombatPlanner().choose(position, new DraftState(),
                new SearchBudget(System.nanoTime(), 1_000));
        var keep = decision.comparisons().stream().filter(plan -> plan.plan().actions().isEmpty())
                .findFirst().orElseThrow();
        check(keep.boardPenalty() >= 8, "valoriser la perte de la 9/1 dans le classement");
        position.ally().updateCreature(creature(18, 2, 6, "G"));
        reply = search.cheapKnockout(next.next(position, List.of()), new SearchBudget(System.nanoTime(), 500));
        check(reply == null, "la 9/1 est protegee quand le petit attaquant doit aussi frapper le garde");
    }

    private static void respectProjectedDamageToHero() {
        GameState position = state(18, 25, 8);
        position.ally().addCreature(creature(6, 9, 1, ""));
        position.enemy().addCreature(creature(19, 4, 3, ""));
        position.enemy().addCreature(creature(21, 5, 5, ""));
        position.enemy().addCreature(creature(23, 3, 4, "G"));
        position.ally().hand.add(new CardInstance(24, card(79, CardType.CREATURE, 8, 8, 8, "B")));
        var decision = new CombatPlanner().choose(position, new DraftState(),
                new SearchBudget(System.nanoTime(), 1_000));
        var untraded = decision.comparisons().stream()
                .filter(plan -> plan.plan().actions().equals(List.of(Action.summon(24)))).findFirst().orElseThrow();
        check(untraded.faceHealth() == 6 && decision.chosen().faceHealth() == 9
                        && decision.chosen().plan().actions().contains(Action.attack(6, 23)),
                "preferer nettoyer le garde pour passer de 6 a 9 PV sous pression");
    }

    private static void spendOneSpareChargeOnLargeWard() {
        GameState position = state(18, 26, 7);
        position.ally().addCreature(creature(8, 4, 1, "B"));
        position.enemy().addCreature(creature(5, 4, 3, "G"));
        position.enemy().addCreature(creature(21, 5, 5, "W"));
        position.ally().hand.add(new CardInstance(6, card(14, CardType.CREATURE, 4, 9, 1, "")));
        position.ally().hand.add(new CardInstance(14, card(99, CardType.CREATURE, 3, 2, 5, "G")));
        var charge = card(83, CardType.CREATURE, 0, 1, 1, "C");
        position.ally().hand.add(new CardInstance(20, charge));
        var chosen = new CombatPlanner().choose(position, new DraftState(),
                new SearchBudget(System.nanoTime(), 1_000)).chosen().plan();
        int clear = chosen.actions().indexOf(Action.attack(8, 5));
        check(clear >= 0 && chosen.actions().subList(clear + 1, chosen.actions().size()).stream()
                        .anyMatch(action -> action.type() == ActionType.ATTACK && action.target() == 21),
                "le coup choisi retire Ward apres avoir elimine le garde : " + chosen.actions());
    }

    private static void clearGuardBeforeUsingChargeOnWard() {
        GameState position = state(16, 29, 7);
        position.ally().addCreature(creature(22, 4, 4, "B"));
        position.enemy().addCreature(creature(5, 4, 3, "G"));
        position.enemy().addCreature(creature(15, 2, 2, ""));
        position.enemy().addCreature(creature(21, 5, 5, "W"));
        position.ally().hand.add(new CardInstance(6, card(14, CardType.CREATURE, 4, 9, 1, "")));
        position.ally().hand.add(new CardInstance(18, card(99, CardType.CREATURE, 3, 2, 5, "G")));
        position.ally().hand.add(new CardInstance(26, card(83, CardType.CREATURE, 0, 1, 1, "C")));
        var decision = new CombatPlanner().choose(position, new DraftState(),
                new SearchBudget(System.nanoTime(), 1_000));
        check(decision.comparisons().stream().anyMatch(plan -> {
            var actions = plan.plan().actions();
            int guard = actions.indexOf(Action.attack(22, 5));
            return guard >= 0 && actions.indexOf(Action.attack(26, 21)) > guard && plan.depth() == 3;
        }), "projeter la riposte apres avoir detruit le garde puis retire le Ward avec une charge");
    }

    private static void considerFreeChargeTrades() {
        GameState position = state(15, 30, 0);
        position.enemy().addCreature(creature(31, 7, 5, "W"));
        position.enemy().addCreature(creature(33, 3, 2, ""));
        var charge = card(83, CardType.CREATURE, 0, 1, 1, "C");
        position.ally().hand.add(new CardInstance(26, charge));
        position.ally().hand.add(new CardInstance(28, charge));
        var decision = new CombatPlanner().choose(position, new DraftState(),
                new SearchBudget(System.nanoTime(), 1_000));
        check(decision.comparisons().stream().anyMatch(plan -> plan.plan().actions().stream()
                        .anyMatch(action -> action.type() == ActionType.ATTACK && action.target() == 31)),
                "considerer une charge qui retire Ward");
        check(decision.comparisons().stream().anyMatch(plan -> plan.plan().actions()
                        .containsAll(List.of(Action.attack(26, 33), Action.attack(28, 33)))),
                "considerer deux charges qui terminent la 3/2");
    }

    private static void keepIdleFreeChargesForLater() {
        GameState position = state(30, 30, 0);
        position.enemy().addCreature(creature(20, 2, 4, "G"));
        var charge = card(83, CardType.CREATURE, 0, 1, 1, "C");
        for (int id = 1; id <= 5; id++) {
            position.ally().hand.add(new CardInstance(id, charge));
        }
        var planner = new CombatPlanner();
        var plan = planner.choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 0)).chosen().plan();
        check(plan.actions().isEmpty(), "garder une charge gratuite inutilisee en main");
        position.ally().hand.add(new CardInstance(6, charge));
        plan = planner.choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 0)).chosen().plan();
        check(plan.actions().size() == 1 && plan.end().ally().hand.size() == 5, "liberer une seule place en main");
    }

    private static void rankOnlyPlansWithSharedHiddenScenario() {
        GameState position = state(30, 30, 2);
        position.ally().addCreature(creature(4, 3, 2, ""));
        position.enemy().addCreature(creature(3, 1, 2, "G"));
        position.enemy().addCreature(creature(9, 1, 1, "GW"));
        position.enemy().addCreature(creature(11, 1, 3, "G"));
        position.enemy().hiddenHand = 1;
        var draft = new DraftState();
        var summon = card(26, CardType.CREATURE, 2, 2, 2, "");
        draft.record(List.of(summon), summon);
        var decision = new CombatPlanner().choose(position, draft, new SearchBudget(System.nanoTime(), 1_000));
        var plans = decision.comparisons();
        check(plans.size() > 3 && decision.hiddenComparison().startsWith("comparee (3/3"),
                "trois candidats compares et une alternative hors selection");
        check(plans.subList(0, 3).stream().allMatch(plan -> plan.scenarios().size() == 2)
                        && plans.subList(3, plans.size()).stream().noneMatch(plan -> plan.scenarios().size() > 1),
                "le classement ajuste reste reserve aux candidats evalues ensemble");
    }

    private static void distinguishSearchCutoffs() {
        GameState position = state(30, 30, 0);
        position.ally().addCreature(creature(10, 2, 2, ""));
        TurnSearch search = new TurnSearch();
        SearchBudget local = new SearchBudget(System.nanoTime(), 500);
        search.find(position, 2, 1, local, 0);
        check(local.truncations().localQuota() == 1 && local.cutoff().isEmpty(), "quota local");

        SearchBudget expired = new SearchBudget(System.nanoTime(), 0);
        search.find(position, 2, 1, expired, 10);
        check(expired.truncations().globalTime() == 1 && expired.truncatedTurns() == 1, "chrono global");
    }

    private static void draftIndex() {
        DraftState draft = new DraftState();
        CardDefinition item = card(1, CardType.GREEN, 7, 1, 1, "");
        CardDefinition weak = card(2, CardType.CREATURE, 4, 1, 2, "");
        CardDefinition strong = card(3, CardType.CREATURE, 2, 3, 3, "W");
        var choice = new DraftStrategy().choose(List.of(item, weak, strong), draft);
        check(choice.index() == 2 && draft.creaturesAt(2) == 1, "indice et mémoire du draft");
    }

    private static void draftCanStopAtDeadline() {
        var first = card(8, CardType.CREATURE, 2, 2, 3, "");
        var second = card(14, CardType.CREATURE, 4, 9, 1, "");
        var draft = new DraftState();
        var choice = new DraftStrategy().choose(List.of(first, second), draft, System.nanoTime());
        check(choice.index() == 0 && choice.scores().size() == 1 && draft.chosenCards().equals(List.of(first)),
                "une échéance dépassée conserve un pick valide");
    }

    private static void wardAndDuplicate() {
        GameState initial = state(30, 30, 2);
        initial.ally().addCreature(creature(10, 2, 4, "LD"));
        initial.ally().addCreature(creature(11, 2, 4, ""));
        initial.enemy().addCreature(creature(20, 1, 2, "GW"));

        // La première attaque retire Ward. Son Lethal et son Drain restent sans effet.
        check(!LEGAL.generate(initial).contains(Action.attack(10, Action.HERO)), "garde bloque le héros");
        GameState first = play(initial, Action.attack(10, 20));
        check(!first.enemy().creature(20).has(Ability.WARD), "Ward consommé");
        check(first.enemy().creature(20).defense() == 2 && first.ally().health == 30, "Ward bloque dégâts et Drain");
        check(first.ally().creature(11).ready() && !first.ally().creature(10).ready(), "instances distinctes");
        check(play(first, Action.attack(11, 20)).enemy().board.isEmpty(), "deuxième attaque retire la cible");
        check(initial.enemy().creature(20).has(Ability.WARD), "isolation des branches");

        CardDefinition same = card(4, CardType.CREATURE, 1, 2, 2, "");
        initial.ally().hand.add(new CardInstance(30, same));
        initial.ally().hand.add(new CardInstance(31, same));
        GameState after = play(initial, Action.summon(31));
        check(after.ally().hand.size() == 1 && after.ally().card(30).definition().equals(same),
                "invoquer un exemplaire laisse l'autre en main");
    }

    private static void itemsAndCharge() {
        GameState state = state(30, 30, 3);
        state.ally().hand.add(new CardInstance(10, card(1, CardType.CREATURE, 1, 3, 3, "")));
        state.ally().hand.add(new CardInstance(11, card(2, CardType.GREEN, 1, 0, 0, "C")));
        state.ally().hand.add(new CardInstance(12, card(3, CardType.RED, 1, -1, -2, "W")));
        state.ally().hand.add(new CardInstance(13, card(4, CardType.BLUE, 0, 0, -3, "")));
        state.enemy().addCreature(creature(20, 0, 2, "GW"));

        state = play(state, Action.summon(10));
        check(!state.ally().creature(10).ready(), "mal d'invocation");
        state = play(state, Action.use(11, 10));
        check(state.ally().creature(10).ready(), "Charge acquise");
        state = play(state, Action.use(12, 20));
        check(state.enemy().board.isEmpty() && state.ally().mana == 0, "retrait du Ward puis défense, coût exact");
        state = play(state, Action.attack(10, Action.HERO));
        state = play(state, Action.use(13, Action.HERO));
        check(state.enemy().health == 24 && state.enemy().nextDraw == 2, "objet bleu gratuit et rune");
    }

    private static void manaAndFatigue() {
        GameState state = state(30, 8, 12);
        state.enemy().maxMana = 13;
        state.enemy().mana = 0;
        state.enemy().bonusMana = true;
        state.enemy().deck = 0;
        state.enemy().rune = 5;
        state.enemy().nextDraw = 2;
        GameState next = new TurnTransition().next(state, List.of());
        check(next.enemy().mana == 12 && !next.enemy().bonusMana, "bonus perdu au plafond");
        check(next.winner() == 0 && next.enemy().health == 0, "deux pioches de fatigue");
    }

    private static void immediateWin() {
        GameState state = state(5, 6, 3);
        state.ally().hand.add(new CardInstance(10, card(1, CardType.CREATURE, 2, 4, 1, "C")));
        state.ally().hand.add(new CardInstance(11, card(2, CardType.BLUE, 1, 0, -2, "")));
        state.enemy().addCreature(creature(20, 0, 2, "G"));
        state.ally().addCreature(creature(12, 2, 2, ""));
        var decision = new CombatPlanner().choose(state, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        check(decision.depth() == 1 && decision.chosen().plan().end().winner() == 0,
                "coup fatal après ouverture du garde et invocation Charge");
    }

    private static void delayedLoss() {
        GameState state = state(4, 30, 0);
        state.ally().addCreature(creature(10, 3, 4, ""));
        state.enemy().addCreature(creature(20, 2, 3, ""));

        var decision = new CombatPlanner().choose(state, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        check(decision.depth() == 3, "horizon complet");
        check(decision.chosen().plan().actions().equals(List.of(Action.attack(10, 20))), "ligne de survie");
        var line = decision.chosen().scenarios().get(0).line();
        int count = 0;
        while (line != null) {
            count++;
            line = line.continuation();
        }
        check(count == 3, "trois tours réellement simulés");
    }

    private static void nonLethalFaceDamage() {
        GameState state = state(30, 27, 0);
        state.ally().addCreature(creature(10, 1, 3, ""));
        state.ally().addCreature(creature(11, 1, 3, ""));
        var decision = new CombatPlanner().choose(state, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        GameState after = decision.chosen().plan().end();
        // Le second dégât donne une carte à l'adversaire. Sans garde ni danger projeté,
        // il reste préférable de mettre cette pression maintenant plutôt que de passer.
        check(after.enemy().health == 25 && after.enemy().nextDraw == 2,
                "deux attaques directes, dont celle qui casse la rune");
    }

    private static void fatigueWinFromRune() {
        GameState initial = state(30, 6, 0);
        initial.enemy().deck = 0;
        initial.enemy().rune = 5;
        initial.enemy().addCreature(creature(20, 0, 1, ""));
        initial.ally().addCreature(creature(10, 1, 3, ""));
        TurnTransition transition = new TurnTransition();

        // Sans dégâts, l'adversaire peut encore sacrifier sa dernière rune à la pioche.
        check(transition.next(initial, List.of()).enemy().health == 5, "la dernière rune absorbe la fatigue");
        var decision = new CombatPlanner().choose(initial, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        GameState after = decision.chosen().plan().end();
        check(decision.chosen().plan().actions().equals(List.of(Action.attack(10, Action.HERO))),
                "casser la dernière rune prime sur le nettoyage du plateau");
        check(after.winner() < 0 && decision.chosen().score().outcome() == 1
                        && transition.next(after, List.of()).winner() == 0,
                "victoire à la pioche adverse et non pendant l'attaque");
    }

    private static void fatigueWithFullHand() {
        HealthRules health = new HealthRules();
        GameState state = state(30, 6, 0);
        state.enemy().deck = 1;
        state.enemy().rune = 0;
        state.enemy().nextDraw = 2;
        state.enemy().hiddenHand = 8;
        check(health.healthAfterDraw(state.enemy(), 3) == 6, "main pleine, la dernière carte reste dans le deck");
        state.enemy().hiddenHand--;
        check(health.healthAfterDraw(state.enemy(), 3) == 0
                        && new TurnTransition().next(state, List.of()).winner() == 0,
                "la dernière carte remplit la main, puis la seconde pioche est fatale");
    }

    private static void breakthroughAfterBuff() {
        // Stephen T11 : il faut user le 7/6, puis faire passer les quatre dégâts de Percée.
        GameState position = state(4, 12, 0);
        position.ally().addCreature(creature(16, 8, 3, "BG"));
        position.ally().addCreature(creature(40, 7, 6, "BG"));
        position.enemy().addCreature(creature(31, 5, 5, "D"));
        position.enemy().addCreature(creature(33, 4, 4, "B"));
        position.enemy().hand.add(new CardInstance(35, card(122, CardType.GREEN, 2, 1, 3, "G")));

        // Deux gardes rendraient le calcul dépendant de l'affectation des deux attaques. Dans
        // le vrai match, la Percée tue sans devoir franchir le deuxième garde.
        GameState reply = new TurnTransition().next(position, List.of());
        var plan = new TurnSearch().find(reply, 1, 1, new SearchBudget(System.nanoTime(), 500), 0).get(0);
        check(plan.end().winner() == 1 && plan.family() == PlanFamily.LETHAL,
                "la recherche dédiée trouve le létal adverse même sans faisceau");

        // Dans un scénario plausible, réserver au moins un plan qui retire cette Percée.
        GameState original = state(4, 23, 11);
        original.ally().addCreature(creature(16, 8, 3, "BG"));
        original.ally().addCreature(creature(36, 3, 1, ""));
        original.enemy().addCreature(creature(31, 5, 5, "D"));
        original.enemy().addCreature(creature(33, 4, 4, "B"));
        original.enemy().hiddenHand = 1;
        CardDefinition bread = card(122, CardType.GREEN, 2, 1, 3, "G");
        original.ally().hand.add(new CardInstance(42, bread));
        original.ally().hand.add(new CardInstance(34, card(40, CardType.CREATURE, 3, 2, 3, "DG")));
        original.ally().hand.add(new CardInstance(38, card(3, CardType.CREATURE, 1, 2, 2, "")));
        original.ally().hand.add(new CardInstance(40, card(70, CardType.CREATURE, 4, 6, 3, "B")));
        original.ally().hand.add(new CardInstance(44, card(70, CardType.CREATURE, 4, 6, 3, "B")));
        DraftState draft = new DraftState();
        draft.record(List.of(bread), bread);
        var decision = new CombatPlanner().choose(original, draft, new SearchBudget(System.nanoTime(), 500));
        check(!decision.chosen().firstReplyLethal()
                        && decision.chosen().plan().end().enemy().board.stream().noneMatch(c -> c.id() == 33),
                "le plan choisi élimine la Percée malgré son potentiel de dégâts au héros");
    }

    private static void symmetricBuffLethal() {
        for (int attackerId : List.of(17, 27)) {
            // nimartinez T14 : les deux 3/1 sont des copies. L'échange de leur identifiant
            // ne doit pas faire disparaître les 20 dégâts rendus possibles par Pie of Power.
            GameState position = state(18, 21, 0);
            position.ally().addCreature(creature(46, 2, 1, "D"));
            position.enemy().maxMana = 11;
            position.enemy().addCreature(creature(attackerId, 3, 1, ""));
            position.enemy().addCreature(creature(37, 1, 1, "L"));
            position.enemy().addCreature(creature(45, 4, 5, ""));
            position.enemy().addCreature(creature(51, 9, 7, "W"));
            position.enemy().hand.add(new CardInstance(55, card(133, CardType.GREEN, 5, 4, 0, "W")));
            GameState reply = new TurnTransition().next(position, List.of());
            var result = new TurnSearch().find(reply, 1, 1, new SearchBudget(System.nanoTime(), 500), 0).get(0);
            check(result.end().winner() == 1, "létal adverse sur les positions symétriques");
        }
    }

    private static void removeThreatWithCharge() {
        // OCA T10 : la 1/1 peut retirer la 7/7 avant qu'un garde ne bloque le Lethal.
        GameState position = state(41, 22, 10);
        position.ally().addCreature(creature(22, 1, 5, "D"));
        position.enemy().addCreature(creature(7, 7, 7, ""));
        position.ally().hand.add(new CardInstance(16, card(20, CardType.CREATURE, 5, 8, 2, "")));
        position.ally().hand.add(new CardInstance(30, card(53, CardType.CREATURE, 4, 1, 1, "CL")));
        CardDefinition guard = card(115, CardType.CREATURE, 8, 5, 5, "GW");
        position.enemy().hiddenHand = 1;
        position.enemy().maxMana = 10;
        DraftState draft = new DraftState();
        draft.record(List.of(guard), guard);
        var decision = new CombatPlanner().choose(position, draft, new SearchBudget(System.nanoTime(), 500));
        check(decision.chosen().plan().actions().contains(Action.attack(30, 7)), "Lethal retire la 7/7 maintenant");
    }

    private static void keepGuardCandidate() {
        // NE0dymium T7 : une 1/6 Guard protège la 7/4 d'une Percée déjà à 4 d'attaque.
        GameState position = state(24, 26, 7);
        position.ally().addCreature(creature(18, 5, 5, "W"));
        position.enemy().addCreature(creature(5, 4, 2, "B"));
        position.enemy().addCreature(creature(7, 2, 1, "CG"));
        position.enemy().addCreature(creature(17, 1, 1, ""));
        position.enemy().addCreature(creature(21, 5, 5, "W"));
        position.ally().hand.add(new CardInstance(26, card(18, CardType.CREATURE, 4, 7, 4, "")));
        position.ally().hand.add(new CardInstance(28, card(4, CardType.CREATURE, 2, 1, 5, "")));
        position.ally().hand.add(new CardInstance(14, card(100, CardType.CREATURE, 3, 1, 6, "G")));
        var decision = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        check(decision.comparisons().stream().anyMatch(plan -> plan.plan().actions().contains(Action.summon(14))),
                "la variante avec garde atteint la comparaison des ripostes");
    }

    private static void expensiveDuplicateDraft() {
        // Stephen, pick 24 : un second Emperor Nightmare concurrence une créature jouable tôt.
        CardDefinition emperor = card(116, CardType.CREATURE, 12, 8, 8, "BCDGLW");
        CardDefinition crab = new CardDefinition(26, CardType.CREATURE, 2, 3, 2, 0, 0, -1, 0);
        DraftState draft = new DraftState();
        DraftEvaluator evaluator = new DraftEvaluator();
        double first = evaluator.evaluate(emperor, draft).total();
        draft.record(List.of(emperor, crab), emperor);
        draft.record(List.of(card(61, CardType.CREATURE, 9, 10, 10, "")),
                card(61, CardType.CREATURE, 9, 10, 10, ""));
        check(evaluator.evaluate(emperor, draft).total() < first, "coût du doublon très tardif");
        check(new DraftStrategy().choose(List.of(emperor, crab), draft, System.nanoTime()).index() == 1,
                "plafond d’un Emperor Nightmare même si le premier choix est le doublon");
        for (int attack : new int[] {5, 6, 8}) {
            var ward = card(1, CardType.CREATURE, 3, attack, 5, "W");
            var lethalWard = card(2, CardType.CREATURE, 3, attack, 5, "LW");
            check((evaluator.abilityValue(lethalWard) > evaluator.abilityValue(ward)) == (attack < 6),
                    "bonus Lethal uniquement sous 6 d’attaque, y compris avec Ward");
        }
    }

    private static void keepSituationalItem() {
        GameState position = state(30, 30, 2);
        position.enemy().addCreature(creature(20, 0, 8, "W"));
        position.ally().hand.add(new CardInstance(10, card(1, CardType.CREATURE, 2, 2, 3, "")));
        position.ally().hand.add(new CardInstance(11, card(2, CardType.RED, 0, 0, 0, "W")));
        var decision = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        check(decision.chosen().plan().actions().equals(List.of(Action.summon(10))),
                "développer sans dépenser un retrait de Ward prématurément");
        check(decision.comparisons().stream().anyMatch(plan -> plan.plan().actions().contains(Action.use(11, 20))),
                "la ligne qui utilise l'objet atteint aussi la comparaison");
    }

    private static void useItemForLethal() {
        GameState position = state(30, 4, 0);
        position.ally().addCreature(creature(10, 4, 3, ""));
        position.enemy().addCreature(creature(20, 0, 4, "G"));
        position.ally().hand.add(new CardInstance(11, card(2, CardType.RED, 0, 0, 0, "G")));
        var decision = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        check(decision.chosen().plan().actions().equals(List.of(Action.use(11, 20), Action.attack(10, Action.HERO))),
                "retirer Guard pour ouvrir le létal");
    }

    private static void useItemForSurvival() {
        GameState position = state(4, 30, 2);
        position.enemy().addCreature(creature(20, 5, 2, ""));
        position.ally().hand.add(new CardInstance(11, card(2, CardType.RED, 2, 0, -2, "")));
        position.ally().hand.add(new CardInstance(12, card(3, CardType.CREATURE, 2, 5, 5, "")));
        var decision = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        check(decision.chosen().plan().actions().equals(List.of(Action.use(11, 20))),
                "jouer le retrait pour éviter le létal visible");
    }

    private static void blockedAttackAbilities() {
        CreatureState ward = creature(20, 1, 1, "GW");
        CreatureState guard = creature(20, 1, 1, "G");
        check(attackAbilityBonus(ward, "D") == 0, "Ward bloque le bonus de Drain");
        check(attackAbilityBonus(ward, "B") == 0, "Ward bloque le bonus de Percée");
        check(attackAbilityBonus(guard, "D") > 0, "Drain vaut un soin contre un garde sans Ward");
        check(attackAbilityBonus(creature(20, 1, 1, "W"), "D") > 0,
                "Drain peut soigner avec une attaque au héros");
    }

    private static void breakthroughTargetQuality() {
        int fragile = attackAbilityBonus(creature(20, 1, 1, ""), "B");
        check(fragile > attackAbilityBonus(creature(20, 1, 4, ""), "B"),
                "la faible défense laisse passer davantage de dégâts");
        check(fragile > attackAbilityBonus(creature(20, 4, 1, ""), "B"),
                "une riposte faible rend la Percée plus intéressante");
    }

    private static int attackAbilityBonus(CreatureState target, String ability) {
        GameState position = state(20, 30, 2);
        position.ally().addCreature(creature(10, 6, 4, ""));
        position.enemy().addCreature(target);
        PositionEvaluator evaluator = new PositionEvaluator();
        int base = evaluator.evaluate(position).board();
        position.ally().updateCreature(creature(10, 6, 4, ability));
        return evaluator.evaluate(position).board() - base;
    }

    private static void preserveSmallCharge() {
        // Replay 931077651, tour 7. Le garde empêche la 1/1 d'atteindre la 3/7.
        GameState position = state(25, 27, 7);
        position.enemy().addCreature(creature(4, 2, 2, "G"));
        position.enemy().addCreature(creature(6, 3, 7, "DL"));
        position.ally().hand.add(new CardInstance(15, card(54, CardType.CREATURE, 3, 2, 2, "L")));
        position.ally().hand.add(new CardInstance(21, card(14, CardType.CREATURE, 4, 9, 1, "")));
        position.ally().hand.add(new CardInstance(23, card(83, CardType.CREATURE, 0, 1, 1, "C")));
        var plan = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(!plan.actions().contains(Action.summon(23)), "garder la 1/1 Charge pour une meilleure cible");
    }

    private static void contextualGuardAndLethal() {
        var evaluator = new PositionEvaluator();
        GameState position = state(30, 30, 7);
        position.ally().addCreature(creature(10, 1, 4, ""));
        position.enemy().addCreature(creature(20, 2, 2, "L"));
        int withoutGuard = evaluator.evaluate(position).board();
        position.ally().updateCreature(creature(10, 1, 4, "G"));
        check(evaluator.evaluate(position).board() == withoutGuard, "un garde sans cible à protéger ne reçoit pas de bonus");
        position.ally().hand.add(new CardInstance(11, card(59, CardType.CREATURE, 7, 7, 7, "")));
        GameState protectedSummon = play(position, Action.summon(11));
        position.ally().updateCreature(creature(10, 1, 4, ""));
        GameState exposedSummon = play(position, Action.summon(11));
        check(evaluator.evaluate(protectedSummon).board() > evaluator.evaluate(exposedSummon).board(),
                "une grosse invocation vaut davantage si un garde bloque le Lethal adverse");
    }

    private static void avoidOneWayTrade() {
        // Replay 931077651, tour 3. La 3/2 meurt en blessant la 3/4.
        GameState position = state(30, 27, 3);
        position.ally().addCreature(creature(1, 3, 2, ""));
        position.enemy().addCreature(creature(2, 2, 1, ""));
        position.enemy().addCreature(creature(10, 3, 4, ""));
        position.ally().hand.add(new CardInstance(7, card(40, CardType.CREATURE, 3, 2, 3, "DG")));
        var plan = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(!plan.actions().contains(Action.attack(1, 10)), "éviter de perdre la 3/2 pour seulement affaiblir la 3/4");
    }

    private static GameState state(int allyHealth, int enemyHealth, int mana) {
        return new GameState(new PlayerState(allyHealth, mana, 20, 25, 1),
                new PlayerState(enemyHealth, 2, 20, 25, 1), 0, 2);
    }

    private static CardDefinition card(int number, CardType type, int cost, int attack, int defense, String keys) {
        return new CardDefinition(number, type, cost, attack, defense, Ability.parse(keys), 0, 0, 0);
    }

    private static void keepSuppressionForBetterTarget() {
        // Combat 931437970, tour 2 du bleu. Le seul gain immédiat est un dégât au héros.
        GameState position = state(30, 30, 2);
        position.ally().addCreature(creature(10, 1, 5, ""));
        position.enemy().addCreature(creature(7, 1, 4, "G"));
        position.ally().hand.add(new CardInstance(6, card(94, CardType.CREATURE, 2, 1, 4, "G")));
        position.ally().hand.add(new CardInstance(14, card(142, CardType.RED, 0, 0, 0, "BCDGLW")));
        var best = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500)).chosen();
        check(best.plan().actions().contains(Action.summon(6)) && best.plan().end().ally().hand.size() == 1,
                "garder Staff of Suppression plutôt que débloquer un seul dégât");
    }

    private static void reserveDecimate() {
        PositionEvaluator evaluator = new PositionEvaluator();
        GameState position = state(29, 31, 6);
        CardDefinition axe = card(150, CardType.RED, 2, 0, -3, "");
        CardDefinition decimate = card(151, CardType.RED, 5, 0, -99, "BCDGLW");
        position.enemy().addCreature(creature(5, 9, 1, ""));
        position.ally().hand.add(new CardInstance(8, decimate));
        position.ally().hand.add(new CardInstance(4, axe));
        GameState withAxe = play(position, Action.use(4, 5));
        GameState withDecimate = play(position, Action.use(8, 5));
        check(evaluator.evaluate(withAxe).board() > evaluator.evaluate(withDecimate).board(),
                "garder le retrait universel quand la hache retire la même cible");
    }

    private static void considerAxeBeforeSacrificingTroll() {
        // Combat 931437970, tour 15 du rouge. La 12/12 restante représente toujours un létal.
        GameState position = state(12, 11, 12);
        position.ally().addCreature(creature(21, 10, 10, ""));
        position.ally().addCreature(creature(37, 1, 2, ""));
        position.enemy().addCreature(creature(18, 12, 2, "BG"));
        position.enemy().addCreature(creature(38, 1, 1, "CDW"));
        position.enemy().addCreature(creature(40, 12, 12, "BG"));
        position.enemy().addCreature(creature(44, 2, 1, ""));
        position.enemy().addCreature(creature(46, 1, 4, ""));
        position.ally().hand.add(new CardInstance(39, card(150, CardType.RED, 2, 0, -3, "")));
        position.ally().hand.add(new CardInstance(43, card(3, CardType.CREATURE, 1, 2, 2, "")));
        position.ally().hand.add(new CardInstance(45, card(40, CardType.CREATURE, 3, 2, 3, "DG")));
        GameState alternative = play(position, Action.use(39, 18));
        alternative = play(alternative, Action.summon(45));
        alternative = play(alternative, Action.summon(43));
        check(alternative.ally().creature(21).defense() == 10, "la hache conserve la 10/10");
        GameState reply = new TurnTransition().next(alternative, List.of());
        reply = play(reply, Action.attack(40, 45));
        reply = play(reply, Action.attack(44, Action.HERO));
        reply = play(reply, Action.attack(46, Action.HERO));
        check(reply.winner() == 1, "la 12/12 et les deux petites créatures ont encore le létal visible");
    }

    private static void preferDevelopmentAgainstSlowGuard() {
        // 931437970, bleu T3. Le retrait coûte la hache et deux attaques contre un garde à 2 d'attaque.
        GameState position = state(30, 29, 3);
        position.ally().addCreature(creature(6, 1, 4, "G"));
        position.ally().addCreature(creature(10, 1, 5, ""));
        position.enemy().addCreature(creature(1, 2, 5, "G"));
        position.enemy().addCreature(creature(7, 1, 4, ""));
        position.ally().hand.add(new CardInstance(4, card(150, CardType.RED, 2, 0, -3, "")));
        position.ally().hand.add(new CardInstance(16, card(40, CardType.CREATURE, 3, 2, 3, "DG")));
        var best = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500)).chosen();
        check(best.plan().actions().contains(Action.summon(16)) && best.plan().end().ally().hand.size() == 1,
                "développer et garder la hache face à une faible pression");
    }

    private static void discountFragileSummonAgainstBreakthrough() {
        GameState position = state(12, 30, 3);
        position.enemy().addCreature(creature(40, 12, 12, "B"));
        position.ally().hand.add(new CardInstance(45, card(40, CardType.CREATURE, 3, 2, 3, "G")));
        PositionEvaluator evaluator = new PositionEvaluator();
        int exposed = evaluator.evaluate(play(position, Action.summon(45))).board() - evaluator.evaluate(position).board();
        position.enemy().updateCreature(creature(40, 12, 12, ""));
        int normal = evaluator.evaluate(play(position, Action.summon(45))).board() - evaluator.evaluate(position).board();
        check(exposed < normal, "une petite invocation a moins de valeur face à une grosse Percée");
    }

    private static void developTrollAndKeepDecimate() {
        // 931437970, rouge T10. La 6/5 adverse coûte 5 mana.
        GameState position = state(24, 27, 10);
        position.ally().addCreature(creature(17, 6, 5, "B"));
        position.enemy().addCreature(creature(2, 4, 2, ""));
        position.enemy().addCreature(new CreatureState(28, 6, 5, Ability.parse("B"), false, false, 5));
        position.ally().hand.add(new CardInstance(21, card(61, CardType.CREATURE, 9, 10, 10, "")));
        position.ally().hand.add(new CardInstance(25, card(151, CardType.RED, 5, 0, -99, "BCDGLW")));
        position.ally().hand.add(new CardInstance(27, card(54, CardType.CREATURE, 3, 2, 2, "L")));
        position.ally().hand.add(new CardInstance(29,
                new CardDefinition(26, CardType.CREATURE, 2, 3, 2, 0, 0, -1, 0)));
        var chosen = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(chosen.actions().contains(Action.summon(21)) && chosen.end().ally().hand.stream()
                .anyMatch(card -> card.id() == 25), "poser la 10/10 et garder Decimate contre une cible à 5 mana");
    }

    private static void threatThroughGuards() {
        GameState position = state(10, 30, 0);
        position.ally().addCreature(creature(1, 0, 8, "G"));
        position.enemy().addCreature(creature(2, 1, 1, "L"));
        position.enemy().addCreature(creature(3, 6, 1, ""));
        position.enemy().addCreature(creature(4, 6, 1, "B"));
        ThreatEvaluator threats = new ThreatEvaluator();
        check(threats.nextAttack(position.enemy(), position.ally()) == 12, "Lethal ouvre les deux attaques directes");
        position.ally().updateCreature(creature(1, 0, 5, "GW"));
        position.ally().addCreature(creature(5, 0, 13, "G"));
        check(threats.nextAttack(position.enemy(), position.ally()) == 1,
                "Lethal libère un garde et Percée passe après le retrait de Ward sur l'autre");
    }

    private static void runePressureOnlyWithSmallHand() {
        var evaluator = new PositionEvaluator();
        for (int hand = 0; hand <= 2; hand++) {
            GameState position = state(30, 26, 0);
            position.enemy().hiddenHand = hand;
            position.ally().addCreature(creature(1, 1, 2, ""));
            GameState after = play(position, Action.attack(1, Action.HERO));
            check(evaluator.evaluate(after).pressure() - evaluator.evaluate(position).pressure() == 2 + hand,
                    "pioches de rune pénalisées seulement devant zéro ou une carte");
        }
    }

    private static void mirrorAccountsForRevealedCards() {
        CardDefinition a = card(7, CardType.CREATURE, 2, 2, 2, "");
        CardDefinition b = card(8, CardType.CREATURE, 2, 2, 3, "");
        CardDefinition c = card(9, CardType.CREATURE, 2, 3, 3, "");
        CardDefinition d = card(10, CardType.CREATURE, 3, 3, 3, "");
        DraftState draft = new DraftState();
        draft.record(List.of(a, b), a);
        draft.record(List.of(a, c), c);
        draft.record(List.of(d), d);
        draft.observe(List.of(), List.of(a.number(), b.number()));
        GameState state = state(30, 30, 1);
        state.enemy().hiddenHand = 1;
        state.enemy().deck = 0;
        var sample = new OpponentModel().sampled(state, draft);
        check(sample.enemyHand().equals(List.of(d)) && sample.enemyDeck().isEmpty(),
                "les deux révélations sont attribuées à des offres distinctes");
    }

    private static void draftCapsRemovalDamage() {
        var evaluator = new DraftEvaluator();
        CardDefinition decimate = card(151, CardType.RED, 5, 0, -99, "BCDGLW");
        CardDefinition equivalent = card(200, CardType.RED, 5, 0, -10, "BCDGLW");
        check(evaluator.intrinsic(decimate) == evaluator.intrinsic(equivalent), "dégâts de retrait plafonnés au draft");
    }

    private static void reserveDecimateAgainstCheapTargets() {
        GameState position = state(30, 30, 5);
        CardDefinition decimate = card(151, CardType.RED, 5, 0, -99, "BCDGLW");
        position.ally().hand.add(new CardInstance(1, decimate));
        position.ally().addCreature(creature(2, 8, 8, ""));
        position.enemy().addCreature(new CreatureState(3, 4, 5, Ability.parse("GW"), false, false, 4));
        var planner = new CombatPlanner();
        var safe = planner.choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        check(safe.chosen().plan().end().ally().hand.size() == 1, "conserver Decimate contre la cible à quatre manas");
        position.enemy().health = 8;
        var win = planner.choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        check(win.chosen().plan().actions().equals(List.of(Action.use(1, 3), Action.attack(2, Action.HERO))),
                "jouer Decimate si le retrait libère le létal immédiat");
    }

    private static void finalRankingKeepsSeveralStrategies() {
        GameState position = state(30, 30, 10);
        position.ally().addCreature(creature(1, 2, 5, ""));
        position.enemy().addCreature(creature(2, 3, 3, ""));
        position.enemy().addCreature(creature(3, 2, 4, ""));
        position.ally().hand.add(new CardInstance(4, card(4, CardType.CREATURE, 2, 3, 4, "")));
        position.ally().hand.add(new CardInstance(5, card(5, CardType.CREATURE, 3, 1, 7, "G")));
        position.ally().hand.add(new CardInstance(6, card(6, CardType.GREEN, 1, 1, 2, "")));
        position.ally().hand.add(new CardInstance(7, card(7, CardType.RED, 2, 0, -3, "")));
        var decision = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        var plans = decision.comparisons();
        check(plans.size() >= 15 && plans.stream().anyMatch(plan -> plan.plan().family() == PlanFamily.ITEMS)
                        && plans.stream().anyMatch(plan -> plan.plan().family() == PlanFamily.PROTECTION)
                        && plans.stream().anyMatch(plan -> plan.plan().family() == PlanFamily.DEVELOPMENT),
                "quinze finalistes de base, dont des stratégies d'objets, de défense et d'invocation");
    }

    private static CreatureState creature(int id, int attack, int defense, String keys) {
        return new CreatureState(id, attack, defense, Ability.parse(keys), false, false);
    }

    private static void preserveDefenseInCompletedTrade() {
        // Replay 931505051, tour 7 du rouge. Les cartes bleues restent cachées.
        var ally = new PlayerState(30, 7, 19, 25, 1);
        var enemy = new PlayerState(18, 6, 16, 15, 2);
        enemy.runeDraw = 1;
        enemy.hiddenHand = 7;
        var position = new GameState(ally, enemy, 0, 12);
        ally.addCreature(creature(15, 3, 2, ""));
        ally.addCreature(creature(17, 2, 2, ""));
        ally.addCreature(creature(19, 5, 6, ""));
        enemy.addCreature(new CreatureState(18, 6, 5, Ability.parse("BD"), false, false, 6));
        ally.hand.add(new CardInstance(5, card(114, CardType.CREATURE, 7, 7, 7, "G")));
        ally.hand.add(new CardInstance(9, card(151, CardType.RED, 5, 0, -99, "BCDGLW")));
        ally.hand.add(new CardInstance(11, card(23, CardType.CREATURE, 7, 8, 8, "")));
        ally.hand.add(new CardInstance(21,
                new CardDefinition(25, CardType.CREATURE, 2, 3, 1, 0, -2, -2, 0)));
        GameState titan = play(position, Action.summon(11));
        GameState smallTrade = play(play(titan, Action.attack(15, 18)), Action.attack(17, 18));
        GameState largeTrade = play(play(play(titan, Action.attack(19, 18)),
                Action.attack(15, Action.HERO)), Action.attack(17, Action.HERO));
        check(smallTrade.enemy().board.isEmpty() && largeTrade.enemy().board.isEmpty()
                && smallTrade.ally().creature(19).defense() == 6 && largeTrade.enemy().health == 13,
                "les deux échanges du replay sont légaux");

        var decision = new CombatPlanner().choose(position, new DraftState(),
                new SearchBudget(System.nanoTime(), 1_000));
        check(decision.chosen().plan().actions().containsAll(
                List.of(Action.summon(11), Action.attack(15, 18), Action.attack(17, 18),
                        Action.attack(19, Action.HERO)))
                && decision.chosen().plan().end().ally().card(9) != null,
                "préserver la 5/6 au tour 7 : " + decision.chosen().plan().actions());
        check(decision.chosen().plan().score().board() > new PositionEvaluator().evaluate(largeTrade).board(),
                "la défense supplémentaire départage les deux échanges à dégâts égaux");

        enemy.health = 5;
        var lethal = new CombatPlanner().choose(position, new DraftState(),
                new SearchBudget(System.nanoTime(), 1_000)).chosen();
        check(lethal.plan().end().winner() == 0 && lethal.plan().actions().stream().allMatch(
                action -> action.equals(Action.attack(action.source(), Action.HERO))),
                "le létal immédiat garde la priorité sur l'échange");
    }

    private static void reserveGreenUntilItSavesCreature() {
        GameState position = state(30, 30, 4);
        position.ally().addCreature(creature(10, 6, 2, ""));
        position.ally().hand.add(new CardInstance(11, card(11, CardType.GREEN, 0, 0, 2, "")));
        var quiet = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(!quiet.actions().contains(Action.use(11, 10)), "garder le bonus de défense sur un plateau calme");

        position.enemy().addCreature(creature(20, 3, 5, "G"));
        var trade = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(trade.actions().containsAll(List.of(Action.use(11, 10), Action.attack(10, 20)))
                        && trade.end().ally().creature(10).defense() == 1,
                "utiliser le bonus de défense pour conserver la 6/2 après l'échange");
    }

    private static void buffZeroAttackChargeForLethal() {
        GameState position = state(30, 7, 4);
        position.ally().addCreature(creature(10, 6, 2, ""));
        position.ally().hand.add(new CardInstance(11, card(11, CardType.CREATURE, 0, 0, 1, "C")));
        position.ally().hand.add(new CardInstance(12, card(12, CardType.GREEN, 0, 1, 0, "")));
        // La 6/2 a déjà attaqué et ne peut plus infliger le dernier point.
        GameState afterAttack = play(position, Action.attack(10, Action.HERO));
        var plan = new CombatPlanner().choose(afterAttack, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(plan.end().winner() == 0 && plan.actions().containsAll(
                List.of(Action.summon(11), Action.use(12, 11), Action.attack(11, Action.HERO))),
                "une Charge à zéro attaque reçoit le dernier point de dégâts");
    }

    private static void draftRewardsTacticalCardsAndPairs() {
        var evaluator = new DraftEvaluator();
        var draft = new DraftState();
        var wall = card(1, CardType.CREATURE, 3, 0, 5, "W");
        var buff = card(2, CardType.GREEN, 2, 2, 0, "");
        double withoutPartner = evaluator.evaluate(wall, draft).flexibility();
        draft.record(List.of(buff), buff);
        check(evaluator.evaluate(wall, draft).flexibility() >= withoutPartner + 2,
                "un seul objet +2 déjà choisi suffit à valoriser fortement le mur");
        var lethal = card(3, CardType.CREATURE, 2, 1, 2, "L");
        var ward = card(4, CardType.CREATURE, 2, 1, 2, "W");
        check(evaluator.evaluate(lethal, draft).total() > evaluator.evaluate(ward, draft).total(),
                "Lethal passe devant Ward à coût et statistiques égaux");
        check(evaluator.abilityValue(card(5, CardType.CREATURE, 0, 0, 1, "C")) > 0
                        && evaluator.abilityValue(card(6, CardType.CREATURE, 2, 1, 2, "")) > 0,
                "bonus de draft pour Charge gratuite et pour la petite attaque");
        var grapes = card(124, CardType.GREEN, 3, 2, 1, "D");
        var helm = card(118, CardType.GREEN, 0, 0, 3, "");
        var drainDeck = new DraftState();
        drainDeck.record(List.of(wall), wall);
        check(new DraftStrategy().choose(List.of(helm, grapes), drainDeck).index() == 1,
                "Blood Grapes passe devant Royal Helm avec une cible qui profite du bonus d’attaque");
    }

    private static void reserveItemForUndrawnPartner() {
        var draft = new DraftState();
        var wall = card(1, CardType.CREATURE, 3, 0, 5, "W");
        var buff = card(2, CardType.GREEN, 5, 2, 0, "");
        draft.record(List.of(wall), wall);
        draft.record(List.of(buff), buff);
        GameState position = state(30, 30, 5);
        position.ally().addCreature(creature(10, 2, 5, ""));
        position.ally().hand.add(new CardInstance(11, buff));
        draft.observe(position.ally().hand, List.of());
        var plan = new CombatPlanner().choose(position, draft, new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(!plan.actions().contains(Action.use(11, 10)), "conserver l'objet pour le partenaire encore en pioche");

        position.enemy().health = 4;
        plan = new CombatPlanner().choose(position, draft, new SearchBudget(System.nanoTime(), 500)).chosen().plan();
        check(plan.end().winner() == 0 && plan.actions().contains(Action.use(11, 10)),
                "dépenser la pièce du combo pour gagner immédiatement");
    }

    private static void durableSummonAtTurnFour() {
        var ally = new PlayerState(30, 4, 21, 25, 1);
        var enemy = new PlayerState(29, 4, 22, 25, 1);
        enemy.hiddenHand = 3;
        var position = new GameState(ally, enemy, 0, 7);
        ally.addCreature(creature(10, 2, 2, "G"));
        ally.addCreature(creature(12, 2, 1, ""));
        enemy.addCreature(creature(5, 1, 4, "G"));
        enemy.addCreature(creature(13, 2, 2, "W"));
        enemy.addCreature(creature(15, 3, 2, "G"));
        ally.hand.add(new CardInstance(2, card(50, CardType.CREATURE, 3, 3, 2, "L")));
        ally.hand.add(new CardInstance(6, new CardDefinition(33, CardType.CREATURE, 4, 4, 3, 0, 0, 0, 1)));
        ally.hand.add(new CardInstance(8, card(68, CardType.CREATURE, 6, 7, 5, "W")));
        ally.hand.add(new CardInstance(14, card(97, CardType.CREATURE, 3, 3, 3, "G")));
        ally.hand.add(new CardInstance(16, card(62, CardType.CREATURE, 12, 12, 12, "BG")));
        ally.hand.add(new CardInstance(18, card(11, CardType.CREATURE, 3, 5, 2, "")));
        var plan = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(plan.actions().containsAll(List.of(Action.summon(6), Action.attack(12, 15))),
                "tour 4 : invoquer la 4/3 et retirer la 3/2 adverse " + plan.actions());
    }

    private static void bonusDrawReservesHandSpace() {
        var position = state(30, 30, 4);
        var evaluator = new PositionEvaluator();
        for (int id = 1; id <= 6; id++) {
            position.ally().hand.add(new CardInstance(id, card(33, CardType.CREATURE, 4, 4, 3, "")));
            if (id >= 5) {
                int baseline = evaluator.evaluate(position).board();
                position.ally().nextDraw++;
                check(evaluator.evaluate(position).board() - baseline == (id == 5 ? 3 : 0),
                        "bonus de pioche supplémentaire à cinq cartes et aucun à six");
                position.ally().nextDraw--;
            }
        }
    }

    private static void reserveLethalAtTurnFive() {
        var ally = new PlayerState(29, 5, 19, 25, 1);
        var enemy = new PlayerState(29, 5, 21, 25, 1);
        enemy.hiddenHand = 3;
        var position = new GameState(ally, enemy, 0, 9);
        ally.addCreature(creature(6, 4, 3, ""));
        enemy.addCreature(creature(1, 4, 5, ""));
        enemy.addCreature(creature(5, 1, 2, "G"));
        enemy.addCreature(creature(13, 2, 2, ""));
        ally.hand.add(new CardInstance(2, card(50, CardType.CREATURE, 3, 3, 2, "L")));
        ally.hand.add(new CardInstance(8, card(68, CardType.CREATURE, 6, 7, 5, "W")));
        ally.hand.add(new CardInstance(14, card(97, CardType.CREATURE, 3, 3, 3, "G")));
        ally.hand.add(new CardInstance(16, card(62, CardType.CREATURE, 12, 12, 12, "BG")));
        ally.hand.add(new CardInstance(18, card(11, CardType.CREATURE, 3, 5, 2, "")));
        ally.hand.add(new CardInstance(20, card(48, CardType.CREATURE, 1, 1, 1, "L")));
        var plan = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(!plan.actions().contains(Action.summon(2))
                        && (plan.actions().contains(Action.summon(14)) || plan.actions().contains(Action.summon(18))),
                "tour 5 : garder le Puff Biter en jouant la 3/3 Guard ou la 5/2 " + plan.actions());
    }

    private static void splitDevelopmentAtTurnEight() {
        var ally = new PlayerState(23, 8, 15, 20, 1);
        var enemy = new PlayerState(29, 8, 17, 25, 1);
        enemy.hiddenHand = 2;
        var position = new GameState(ally, enemy, 0, 15);
        ally.addCreature(creature(8, 7, 5, ""));
        enemy.addCreature(creature(1, 4, 5, ""));
        enemy.addCreature(creature(19, 7, 7, "B"));
        enemy.addCreature(creature(21, 1, 1, "L"));
        ally.hand.add(new CardInstance(2, card(50, CardType.CREATURE, 3, 3, 2, "L")));
        ally.hand.add(new CardInstance(14, card(97, CardType.CREATURE, 3, 3, 3, "G")));
        ally.hand.add(new CardInstance(16, card(62, CardType.CREATURE, 12, 12, 12, "BG")));
        ally.hand.add(new CardInstance(24, card(12, CardType.CREATURE, 3, 2, 5, "")));
        ally.hand.add(new CardInstance(28, new CardDefinition(134, CardType.GREEN, 4, 2, 2, 0, 0, 0, 1)));
        ally.hand.add(new CardInstance(30, card(100, CardType.CREATURE, 3, 1, 6, "G")));
        var decision = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        var split = List.of(Action.summon(14), Action.summon(24), Action.attack(8, 19));
        check(decision.comparisons().stream().anyMatch(assessment -> assessment.plan().actions().containsAll(split)),
                "tour 8 : comparer le développement réparti après le retrait de la 7/7 "
                        + decision.comparisons().stream().map(assessment -> assessment.plan().actions()).toList());
    }

    private static void powerfulAttackAbilityTargets() {
        var position = state(20, 30, 5);
        position.ally().addCreature(creature(10, 5, 2, ""));
        position.enemy().addCreature(creature(20, 0, 3, ""));
        var evaluator = new PositionEvaluator();
        int plain = evaluator.evaluate(position).board();
        position.ally().updateCreature(creature(10, 5, 2, "D"));
        int fragileDrain = evaluator.evaluate(position).board() - plain;
        position.ally().updateCreature(creature(10, 5, 5, "W"));
        int protectedBase = evaluator.evaluate(position).board();
        position.ally().updateCreature(creature(10, 5, 5, "DW"));
        check(evaluator.evaluate(position).board() - protectedBase > fragileDrain,
                "Drain profite de la défense et de Ward sur une grosse créature");
        position.ally().updateCreature(creature(10, 5, 2, "B"));
        int pierce = evaluator.evaluate(position).board() - plain;
        position.ally().updateCreature(creature(10, 7, 2, ""));
        int strongerBase = evaluator.evaluate(position).board();
        position.ally().updateCreature(creature(10, 7, 2, "B"));
        check(evaluator.evaluate(position).board() - strongerBase > pierce,
                "Percée augmente avec l’attaque et les dégâts excédentaires");
        position.enemy().updateCreature(creature(20, 0, 7, ""));
        int blocked = evaluator.evaluate(position).board();
        position.ally().updateCreature(creature(10, 7, 2, ""));
        check(evaluator.evaluate(position).board() == blocked, "pas de bonus Percée sans excédent");
    }

    private static void preserveDrainWhenTrading() {
        var position = state(2, 26, 11);
        position.ally().addCreature(creature(16, 5, 3, ""));
        position.ally().addCreature(creature(34, 2, 2, ""));
        position.ally().addCreature(creature(38, 7, 7, ""));
        position.ally().addCreature(creature(40, 2, 1, "D"));
        position.enemy().addCreature(creature(33, 2, 2, ""));
        position.enemy().addCreature(creature(35, 4, 1, ""));
        var plan = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(plan.actions().contains(Action.attack(40, Action.HERO)) && plan.end().ally().health == 4
                        && plan.end().ally().creature(40).defense() == 1 && plan.end().enemy().board.isEmpty(),
                "le Drain soigne et survit après avoir nettoyé le plateau du tour 11");

        var comparison = state(30, 30, 4);
        comparison.ally().addCreature(creature(10, 5, 5, ""));
        var evaluator = new PositionEvaluator();
        int plain = evaluator.evaluate(comparison).board();
        comparison.ally().updateCreature(creature(10, 4, 2, "D"));
        check(evaluator.evaluate(comparison).board() > plain, "le Drain 4/2 vaut plus que la 5/5 ordinaire");
    }

    private static void drainDependsOnNextAttack() {
        check(attackAbilityBonus(creature(20, 1, 1, "L"), "D")
                        < attackAbilityBonus(creature(20, 1, 1, ""), "D"),
                "Lethal adverse réduit la valeur du Drain exposé");
        var position = state(30, 30, 4);
        position.enemy().addCreature(creature(20, 4, 3, ""));
        var evaluator = new PositionEvaluator();
        int plain = evaluator.evaluate(position).board();
        position.enemy().updateCreature(creature(20, 4, 3, "D"));
        int drain = evaluator.evaluate(position).board();
        position.enemy().updateCreature(creature(20, 4, 3, "L"));
        check(drain < plain && evaluator.evaluate(position).board() < drain,
                "Drain adverse compte à pleins PV, avec un poids inférieur à Lethal");
        position.enemy().updateCreature(creature(20, 1, 3, ""));
        int small = evaluator.evaluate(position).board();
        position.enemy().updateCreature(creature(20, 1, 3, "D"));
        check(evaluator.evaluate(position).board() == small, "pas de bonus récurrent pour Drain à 1 d’attaque");
        position.enemy().updateCreature(creature(20, 2, 3, ""));
        int threshold = evaluator.evaluate(position).board();
        position.enemy().updateCreature(creature(20, 2, 3, "D"));
        check(evaluator.evaluate(position).board() < threshold, "le bonus récurrent de Drain commence à 2 d’attaque");
    }

    private static void prioritizeNeutralizingAttack() {
        GameState position = state(30, 30, 4);
        position.enemy().addCreature(creature(20, 2, 5, ""));
        position.enemy().addCreature(creature(21, 3, 5, ""));
        position.enemy().addCreature(creature(22, 0, 5, ""));
        position.ally().hand.add(new CardInstance(11, card(11, CardType.RED, 1, -2, 0, "")));
        var neutralized = play(position, Action.use(11, 20));
        var weakened = play(position, Action.use(11, 21));
        var evaluator = new PositionEvaluator();
        check(neutralized.enemy().creature(20).defense() == 5
                        && evaluator.evaluate(neutralized).board() > evaluator.evaluate(weakened).board(),
                "à baisse d’attaque égale, préférer une neutralisation sans KO");
        var alreadyHarmless = play(position, Action.use(11, 22));
        check(evaluator.evaluate(neutralized).board() - evaluator.evaluate(weakened).board() == 3
                        && evaluator.evaluate(weakened).board() - evaluator.evaluate(alreadyHarmless).board() == 8,
                "le bonus de neutralisation exige une attaque positive avant l’objet");
    }

    private static void discountLethalSummonAgainstSmallCreatures() {
        GameState position = state(30, 30, 4);
        position.ally().addCreature(new CreatureState(10, 1, 2, 0, true, false));
        position.enemy().addCreature(creature(20, 1, 1, ""));
        position.enemy().addCreature(creature(21, 1, 1, ""));
        var evaluator = new PositionEvaluator();
        int plain = evaluator.evaluate(position).board();
        position.ally().updateCreature(new CreatureState(10, 1, 2, Ability.parse("L"), true, false));
        check(evaluator.evaluate(position).board() == plain - 1,
                "les deux petites créatures peuvent éliminer l’invocation avant son premier coup");

        position.ally().addCreature(creature(11, 0, 5, "G"));
        int protectedLethal = evaluator.evaluate(position).board();
        position.ally().updateCreature(new CreatureState(10, 1, 2, 0, true, false));
        check(protectedLethal > evaluator.evaluate(position).board(),
                "un garde qui couvre l’invocation préserve la valeur de Lethal");
    }

    private static void keepChargeWhenOrdinarySummonIsAvailable() {
        GameState position = state(30, 30, 4);
        position.ally().hand.add(new CardInstance(11, card(14, CardType.CREATURE, 4, 9, 1, "")));
        position.ally().hand.add(new CardInstance(12, card(12, CardType.CREATURE, 4, 4, 7, "C")));
        var plan = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(plan.actions().contains(Action.summon(11)) && !plan.actions().contains(Action.summon(12)),
                "préférer la 9/1 quand la Charge ne permet aucun KO");
    }

    private static void tradeWithSmallerLethalAndAttackHero() {
        GameState position = state(30, 29, 4);
        position.ally().addCreature(creature(10, 3, 1, "L"));
        position.ally().addCreature(creature(11, 1, 1, "L"));
        position.enemy().addCreature(creature(20, 5, 7, "G"));
        var planner = new CombatPlanner();
        var plan = planner.choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(plan.actions().equals(List.of(Action.attack(11, 20), Action.attack(10, Action.HERO))),
                "sacrifier la 1/1 pour le même KO et attaquer avec la 3/1");

        position.ally().board.removeIf(creature -> creature.id() == 10);
        position.enemy().board.clear();
        plan = planner.choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(plan.actions().equals(List.of(Action.attack(11, Action.HERO))),
                "prendre le point de dégâts gratuit avec la 1/1 Lethal");
    }

    private static void replayLethalSpendsSmallerAttacker() {
        GameState position = state(19, 21, 10);
        position.enemy().rune = 20;
        position.ally().addCreature(creature(19, 3, 1, "L"));
        position.ally().addCreature(creature(23, 1, 1, "L"));
        position.ally().addCreature(creature(25, 9, 1, ""));
        position.ally().addCreature(creature(29, 9, 1, ""));
        position.enemy().addCreature(creature(24, 8, 8, "BG"));
        position.ally().hand.add(new CardInstance(27, card(88, CardType.CREATURE, 5, 4, 4, "C")));
        var plan = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(plan.end().winner() == 0 && plan.actions().get(0).equals(Action.attack(23, 24)),
                "la 1/1 et la 3/1 ouvrent le même létal, sacrifier la 1/1");
        check(plan.actions().contains(Action.attack(19, Action.HERO))
                        && !plan.actions().contains(Action.summon(27)),
                "les 21 dégâts du plateau suffisent sans invoquer la Charge");
    }

    private static void replayChargePopsWard() {
        var ally = new PlayerState(17, 8, 16, 15, 1);
        var enemy = new PlayerState(33, 2, 17, 25, 1);
        enemy.maxMana = 7;
        enemy.hiddenHand = 4;
        var position = new GameState(ally, enemy, 0, 14);
        ally.addCreature(creature(3, 2, 4, "G"));
        ally.addCreature(creature(21, 1, 1, "L"));
        enemy.addCreature(creature(16, 2, 2, "W"));
        enemy.addCreature(creature(26, 1, 1, "L"));
        var lunger = card(14, CardType.CREATURE, 4, 9, 1, "");
        ally.hand.add(new CardInstance(5, card(86, CardType.CREATURE, 3, 1, 5, "C")));
        ally.hand.add(new CardInstance(7, lunger));
        ally.hand.add(new CardInstance(23, card(48, CardType.CREATURE, 1, 1, 1, "L")));
        ally.hand.add(new CardInstance(25, lunger));
        ally.hand.add(new CardInstance(27, card(88, CardType.CREATURE, 5, 4, 4, "C")));
        var plan = new CombatPlanner().choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 500))
                .chosen().plan();
        check(plan.actions().contains(Action.attack(5, 16)) && plan.end().ally().creature(5).defense() == 3,
                "la Charge retire Ward et survit : " + plan.actions());
    }

    private static void finishTurnWhenSearchTimesOut() {
        var planner = new CombatPlanner();
        var opening = state(30, 30, 2);
        opening.enemy().addCreature(creature(20, 1, 2, ""));
        opening.ally().hand.add(new CardInstance(11, card(8, CardType.CREATURE, 2, 2, 3, "")));
        var plan = planner.choose(opening, new DraftState(), new SearchBudget(System.nanoTime(), 0)).chosen().plan();
        check(plan.actions().equals(List.of(Action.summon(11))),
                "une invocation légale reste disponible quand le chrono coupe la recherche");

        var position = state(9, 21, 9);
        position.enemy().rune = 20;
        position.ally().addCreature(creature(26, 2, 1, "D"));
        position.ally().hand.add(new CardInstance(12, card(12, CardType.GREEN, 0, 1, 0, "")));
        plan = planner.choose(position, new DraftState(), new SearchBudget(System.nanoTime(), 0)).chosen().plan();
        check(plan.actions().equals(List.of(Action.attack(26, Action.HERO)))
                        && plan.end().ally().health == 11 && plan.end().enemy().health == 19
                        && plan.end().enemy().runeDraw == 1,
                "le coup direct est joué même s’il brise une rune, sans dépenser l’objet");
    }

    private static void wardValueDependsOnTheExchange() {
        var evaluator = new PositionEvaluator();
        var position = state(30, 30, 4);
        position.ally().addCreature(creature(10, 3, 2, "W"));
        position.enemy().addCreature(creature(20, 3, 4, ""));
        var exposed = position.copy();
        exposed.ally().updateCreature(creature(10, 3, 2, ""));
        int savedByWard = evaluator.evaluate(position).board() - evaluator.evaluate(exposed).board();
        position.enemy().addCreature(creature(21, 3, 4, ""));
        exposed.enemy().addCreature(creature(21, 3, 4, ""));
        check(savedByWard > evaluator.evaluate(position).board() - evaluator.evaluate(exposed).board(),
                "le Ward allié vaut davantage quand il évite le KO au prochain tour");

        position = state(30, 30, 4);
        position.ally().addCreature(creature(10, 9, 1, ""));
        position.ally().addCreature(creature(11, 1, 5, "C"));
        position.enemy().addCreature(creature(20, 2, 2, "W"));
        exposed = position.copy();
        exposed.enemy().updateCreature(creature(20, 2, 2, ""));
        int opensSacrifice = evaluator.evaluate(exposed).board() - evaluator.evaluate(position).board();
        position.ally().addCreature(creature(12, 2, 4, ""));
        exposed.ally().addCreature(creature(12, 2, 4, ""));
        check(evaluator.evaluate(exposed).board() - evaluator.evaluate(position).board() > opensSacrifice,
                "retirer Ward vaut davantage si une créature alliée peut ensuite tuer la cible et survivre");
    }

    private static GameState play(GameState state, Action action) {
        check(LEGAL.generate(state).contains(action), "action légale : " + action);
        return SIMULATOR.apply(state, action);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
