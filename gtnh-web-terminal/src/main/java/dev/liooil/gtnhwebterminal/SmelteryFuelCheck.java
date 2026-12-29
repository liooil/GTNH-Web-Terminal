package dev.liooil.gtnhwebterminal;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** One server-thread observation. Only the current observation can authorize a placement. */
final class SmelteryFuelCheck {
    static final SmelteryFuelCheck UNAVAILABLE = new SmelteryFuelCheck("unavailable", false);
    private final String source;
    private final boolean backpackFuel;

    SmelteryFuelCheck(boolean candidate, boolean backpackFuel) {
        this(candidate ? "candidate" : "none", backpackFuel);
    }

    private SmelteryFuelCheck(String source, boolean backpackFuel) {
        this.source = source;
        this.backpackFuel = backpackFuel;
    }

    JsonObject describe() {
        JsonObject out = new JsonObject();
        out.addProperty("source", source);
        if (this != UNAVAILABLE) out.addProperty("backpackFuel", backpackFuel);
        return out;
    }

    void requirePlacement(JsonObject request) throws ActionProblem {
        if (this == UNAVAILABLE) throw new ActionProblem(409, "无法检查冶炼炉燃料，请刷新后重新核对");
        JsonElement expected = request.get("expectedLavaSource");
        JsonElement confirm = request.get("confirmNoFuel");
        boolean sawCandidate = new JsonPrimitive("candidate").equals(expected);
        boolean sawNone = new JsonPrimitive("none").equals(expected);
        if (expected != null && !sawCandidate && !sawNone)
            throw new ActionProblem(400, "岩浆预检状态无效");
        if (confirm != null && (!confirm.isJsonPrimitive() || !confirm.getAsJsonPrimitive().isBoolean()))
            throw new ActionProblem(400, "无燃料确认参数无效");
        if (!"none".equals(source)) return;
        if (sawCandidate) throw new ActionProblem(409, "岩浆候选源已变化，请刷新后重新核对蓝图");
        if (!backpackFuel && !(sawNone && confirm != null && confirm.getAsBoolean()))
            throw new ActionProblem(409, "当前无合格岩浆源或背包燃料，网页不能拆炉，请重新核对并明确确认");
    }
}
