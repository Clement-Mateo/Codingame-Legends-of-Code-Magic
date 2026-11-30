package locm.combat.search;

import java.util.List;
import locm.combat.evaluation.CombatScore;

/** La note d'un plan est celle de son scénario le moins favorable parmi ceux comparés. */
public record PlanAssessment(TurnPlan plan, CombatScore score, List<ScenarioResult> scenarios,
                             List<CounterCheck> counters, boolean firstReplyLethal, CombatScore visibleReply) {
}
