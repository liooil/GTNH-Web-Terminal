package dev.liooil.gtnhwebterminal;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** No world or server. Exercise the actual placement gate with the deployed Gson version. */
public final class SmelteryFuelRegression {
    private static void expect(SmelteryFuelCheck now, String json, int status) {
        JsonObject request = new JsonParser().parse(json).getAsJsonObject();
        try {
            now.requirePlacement(request);
            if (status != 200) throw new AssertionError("Unexpected approval: " + json);
        } catch (ActionProblem e) {
            if (e.status != status) throw new AssertionError(json, e);
        }
    }

    public static void main(String[] args) {
        SmelteryFuelCheck local = new SmelteryFuelCheck(true, false);
        SmelteryFuelCheck empty = new SmelteryFuelCheck(false, false);
        SmelteryFuelCheck carried = new SmelteryFuelCheck(false, true);
        String quoted = "{\"expectedLavaSource\":\"candidate\"}";
        String noSource = "{\"expectedLavaSource\":\"none\"}";
        String accepted = "{\"expectedLavaSource\":\"none\",\"confirmNoFuel\":true}";
        assert local.describe().entrySet().size() == 2;
        assert local.describe().get("source").getAsString().equals("candidate");
        assert empty.describe().get("source").getAsString().equals("none");
        assert carried.describe().get("backpackFuel").getAsBoolean();
        assert !SmelteryFuelCheck.UNAVAILABLE.describe().has("backpackFuel");
        expect(local, "{}", 200);
        expect(local, quoted, 200);
        expect(empty, quoted, 409);
        expect(empty, "{}", 409);
        expect(empty, noSource, 409);
        expect(empty, "{\"confirmNoFuel\":true}", 409);
        expect(empty, "{\"expectedLavaSource\":\"none\",\"confirmNoFuel\":\"true\"}", 400);
        expect(empty, "{\"expectedLavaSource\":\"candidate\",\"confirmNoFuel\":true}", 409);
        expect(empty, accepted, 200);
        expect(carried, "{}", 200);
        expect(carried, noSource, 200);
        expect(carried, quoted, 409); // Re-quote changed terrain even when a fresh quote would pass.
        expect(SmelteryFuelCheck.UNAVAILABLE, accepted, 409);
    }
}
