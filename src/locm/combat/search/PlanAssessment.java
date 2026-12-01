package locm.combat.search;

import java.util.List;
import locm.combat.evaluation.CombatScore;

public record PlanAssessment(TurnPlan plan, CombatScore score, List<ScenarioResult> scenarios,
                             boolean firstReplyLethal, boolean lethalInconclusive, boolean earlyDecimate,
                             CombatScore visibleReply, int depth,
                             int visibleBoard, int boardPenalty, int faceHealth) {
}
