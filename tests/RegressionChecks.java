import java.util.List;
import locm.combat.action.Action;
import locm.combat.evaluation.PositionEvaluator;
import locm.combat.rules.ActionSimulator;
import locm.combat.rules.HealthRules;
import locm.combat.rules.LegalActionGenerator;
import locm.combat.rules.TurnTransition;
import locm.combat.search.CombatPlanner;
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
        System.out.println("28 vérifications de régression réussies.");
    }

    private static void draftIndex() {
        DraftState draft = new DraftState();
        CardDefinition item = card(1, CardType.GREEN, 7, 1, 1, "");
        CardDefinition weak = card(2, CardType.CREATURE, 4, 1, 2, "");
        CardDefinition strong = card(3, CardType.CREATURE, 2, 3, 3, "W");
        var choice = new DraftStrategy().choose(List.of(item, weak, strong), draft);
        check(choice.index() == 2 && draft.creaturesAt(2) == 1, "indice et mémoire du draft");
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

        // Deux attaques adverses à 2 tueraient le bot si on ignorait la seconde réponse.
        var decision = new CombatPlanner().choose(state, new DraftState(), new SearchBudget(System.nanoTime(), 500));
        check(decision.depth() == 4, "horizon complet");
        check(decision.chosen().plan().actions().equals(List.of(Action.attack(10, 20))), "ligne de survie");
        var line = decision.chosen().scenarios().get(0).line();
        int count = 0;
        while (line != null) {
            count++;
            line = line.continuation();
        }
        check(count == 4, "quatre tours réellement simulés");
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
        check(new DraftStrategy().choose(List.of(emperor, crab), draft).index() == 1, "priorité au drop à 2");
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
        position.enemy().addCreature(new CreatureState(28, 6, 5, Ability.parse("B"), false, false, 5, 5));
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

    private static CreatureState creature(int id, int attack, int defense, String keys) {
        return new CreatureState(id, attack, defense, Ability.parse(keys), false, false);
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
