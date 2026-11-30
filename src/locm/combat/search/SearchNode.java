package locm.combat.search;

import java.util.List;

/** Cache local : approfondir un scénario réutilise les mêmes séquences déjà générées à ce nœud. */
final class SearchNode {
    final TurnPlan plan;
    List<SearchNode> replies;

    SearchNode(TurnPlan plan) {
        this.plan = plan;
    }
}
