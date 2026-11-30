package locm.io;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringTokenizer;
import locm.model.Ability;
import locm.model.CardDefinition;
import locm.model.CardInstance;
import locm.model.CardType;
import locm.model.CreatureState;
import locm.model.GameState;
import locm.model.PlayerState;

/** Convertit le protocole et réconcilie les ressources simulables avec les observations réelles. */
public final class TurnParser {
    private int battleTurns;
    private boolean second;
    private boolean allyBonus;
    private boolean enemyBonus;
    private final Map<Integer, CardDefinition> draftCards = new HashMap<>();

    public ParsedTurn read(TurnInput input) throws IOException {
        PlayerState ally = readPlayer(input);
        PlayerState enemy = readPlayer(input);
        enemy.hiddenHand = input.nextInt();
        int actions = input.nextInt();
        List<Integer> played = new ArrayList<>();
        int enemySpent = 0;
        boolean knownSpend = true;

        // Une invocation ou un objet révèle un choix adverse. Les attaques qui suivent ne sont
        // pas de nouveaux choix et ne doivent pas être comptées plusieurs fois dans le modèle.
        for (int i = 0; i < actions; i++) {
            StringTokenizer tokens = new StringTokenizer(input.readLine());
            int number = Integer.parseInt(tokens.nextToken());
            String verb = tokens.nextToken();
            if (verb.equals("SUMMON") || verb.equals("USE")) {
                played.add(number);
                CardDefinition revealed = draftCards.get(number);
                if (revealed == null) {
                    knownSpend = false;
                } else {
                    enemySpent += revealed.cost();
                }
            }
        }

        // Pendant le draft, les entrées décrivent l'offre commune. En combat, leur position indique
        // si la carte est en main ou sur l'un des deux plateaux.
        boolean draft = ally.mana == 0;
        int count = input.nextInt();
        List<CardDefinition> offer = new ArrayList<>(draft ? count : 0);
        for (int i = 0; i < count; i++) {
            int number = input.nextInt();
            int id = input.nextInt();
            int location = input.nextInt();
            CardDefinition card = readCard(input, number);
            if (draft) {
                offer.add(card);
                draftCards.put(card.number(), card);
            } else if (location == 0) {
                ally.hand.add(new CardInstance(id, card));
            } else {
                PlayerState owner = location == 1 ? ally : enemy;
                // Les statistiques du plateau sont courantes. Le draft conserve la défense imprimée.
                int printedDefense = draftCards.getOrDefault(number, card).defense();
                owner.addCreature(new CreatureState(id, card.attack(), card.defense(), card.abilities(),
                        false, false, card.cost(), printedDefense));
            }
        }
        if (draft) {
            return new ParsedTurn(List.copyOf(offer), null, List.of());
        }

        // Le second joueur bénéficie d'un mana supplémentaire tant qu'il ne dépense pas tout.
        // Avant son premier tour, son compteur a une valeur particulière que l'on ne compare pas.
        if (battleTurns == 0) {
            second = ally.mana == 2;
            allyBonus = second;
            enemyBonus = !second;
        }
        int allyBase = Math.min(battleTurns + 1, 12);
        int enemyBase = Math.min(battleTurns + (second ? 1 : 0), 12);
        allyBonus &= ally.mana > allyBase;
        if (battleTurns > 0 || second) {
            enemyBonus &= enemy.mana > enemyBase;
        }
        ally.bonusMana = allyBonus;
        enemy.bonusMana = enemyBonus;
        // Le protocole affiche le mana maximal adverse. Ses actions révèlent le mana réellement
        // dépensé, ce qui permet de décider si le bonus disparaîtra à son prochain tour.
        if (knownSpend) {
            enemy.mana = Math.max(0, enemy.maxMana - enemySpent);
        }
        ally.nextDraw = 1;
        GameState battle = new GameState(ally, enemy, 0, battleTurns * 2 + (second ? 1 : 0));
        battleTurns++;
        return new ParsedTurn(List.of(), battle, List.copyOf(played));
    }

    private static PlayerState readPlayer(TurnInput input) throws IOException {
        return new PlayerState(input.nextInt(), input.nextInt(), input.nextInt(), input.nextInt(), input.nextInt());
    }

    private static CardDefinition readCard(TurnInput input, int number) throws IOException {
        CardType type = CardType.values()[input.nextInt()];
        int cost = input.nextInt();
        int attack = input.nextInt();
        int defense = input.nextInt();
        int abilities = Ability.parse(input.next());
        return new CardDefinition(number, type, cost, attack, defense, abilities,
                input.nextInt(), input.nextInt(), input.nextInt());
    }
}
