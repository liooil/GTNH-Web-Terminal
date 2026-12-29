package dev.liooil.gtnhwebterminal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.UUID;
import com.google.gson.Gson;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

public class MiningRegression {
    interface Attempt { void run() throws Exception; }
    static void reject(Attempt action) throws Exception {
        try { action.run(); throw new AssertionError("accepted invalid operation"); }
        catch (ActionProblem expected) {}
    }

    static boolean big(String material) {
        return MiningRegion.ore(material) && !material.startsWith("~");
    }

    static void drain(MiningRegion r) throws Exception {
        int body = r.remaining, seen = 0, exposure = 0;
        int initial = r.view().get("exposed").getAsInt();
        for (String key : r.left.keySet()) if (key.startsWith("out:")) {
            while (r.target(key,0) != null) {
                exposure++;
                if (big(r.target(key,0))) seen++;
                r.take(key,0);
            }
            reject(() -> r.take(key,0));
        }
        assert exposure == initial;
        assert r.view().get("exposed").getAsInt() == 0;
        while (r.target("down",0) != null) {
            if (big(r.target("down",0))) seen++;
            r.take("down",0);
            int d = r.depth;
            while (r.target("along",d) != null) {
                if (big(r.target("along",d))) seen++;
                assert r.exhausted == (body > 0 && r.remaining == 0);
                r.take("along",d);
            }
        }
        assert r.exhausted == (body > 0) && body == seen && r.remaining == 0;
    }

    public static void main(String[] args) throws Exception {
        Gson gson = new Gson();
        Path root = Files.createTempDirectory(java.nio.file.Paths.get("."),"mining");
        UUID id = UUID.randomUUID();
        MiningStore store = new MiningStore(root,id);
        MiningRegion r = store.explore(0,123);
        assert r.depth == 0 && r.view().equals(store.read(1).view());
        assert !r.view().toString().matches(".*(remaining|shaft|salt|seams|positions|mix|seed).*");
        reject(() -> new MiningStore(root,UUID.randomUUID()).read(1));
        reject(() -> store.explore(0,777));
        reject(() -> r.target("along",1));
        reject(() -> MiningOre.requireLevel(0,1));
        MiningOre.requireLevel(1,1);
        MiningRegion mirror = MiningGenerator.generate(123);
        mirror.number = 1;
        assert gson.toJson(r).equals(gson.toJson(mirror));
        int first = 0;
        for (int d : r.seams.keySet()) if (r.seams.get(d).length >= 4) { first = d; break; }
        assert first > 0;
        while (r.depth < first) {
            r.take("down",0);
            store.commit(r, () -> {});
            mirror.take("down",0);
        }
        r.take("along",first);
        store.commit(r, () -> {});
        MiningRegion again = new MiningStore(root,id).read(1);
        again.take("down",0);
        mirror.take("down",0);
        mirror.take("along",first);
        assert again.view().equals(mirror.view());
        assert again.layer(first).equals(mirror.layer(first));
        reject(() -> store.commit(again, () -> { throw new ActionProblem(409,"rejected"); }));
        assert store.read(1).view().equals(r.view());
        store.commit(again, () -> {});
        reject(() -> store.commit(again, () -> {throw new AssertionError();}));
        reject(() -> store.remove(1,r.revision));
        store.remove(1,again.revision);
        reject(() -> store.current(1,0));
        assert store.list(99).getAsJsonArray("records").size() == 0;
        reject(() -> store.explore(0,42));
        MiningRegion pending = store.explore(1,42);
        pending.take("down",0);
        try { store.commit(pending, () -> {throw new IllegalStateException("interrupted");}); }
        catch (IllegalStateException expected) {}
        reject(() -> store.read(2));
        assert store.list(99).getAsJsonArray("records").get(0).getAsJsonObject().get("locked").getAsBoolean();

        boolean dry = false, exposed = false;
        for (int seed = 0; seed < 500 && !(dry && exposed); seed++) {
            MiningRegion sample = MiningGenerator.generate(seed);
            boolean miss = sample.remaining > 0 && java.util.Arrays.stream(sample.shaft).noneMatch(MiningRegression::big);
            boolean surface = sample.view().get("exposed").getAsInt() > 0;
            if (miss || surface) drain(sample);
            dry |= miss;
            exposed |= surface;
        }
        assert dry && exposed;
        for (String face : new String[]{"down","out:Iron"}) {
            MiningRegion mouth = new MiningRegion();
            mouth.exposedMouth = true;
            mouth.shaft = new String[]{"Iron","-"};
            mouth.deposit("out:Iron",1);
            mouth.remaining=1;
            assert mouth.source("down").equals("out:Iron");
            mouth.take(face,0);
            assert mouth.depth==1 && mouth.exhausted && mouth.target("down",0).equals("-");
            reject(() -> mouth.take("out:Iron",0));
        }
        boolean sawMouth = false;
        for (int seed = 0; seed < 500; seed++) {
            MiningRegion sample = MiningGenerator.generate(seed);
            if (!sample.exposedMouth) continue;
            sawMouth = true;
            assert sample.seams.containsKey(1) : "exposed mouth must expose along layer 1";
            sample.take("down",0); // Spending the shared mouth block reaches the next layer.
            assert sample.depth == 1 && sample.target("along",1) != null;
            break;
        }
        assert sawMouth;
        MiningRegion empty = new MiningRegion();
        empty.shaft = new String[]{"~Copper","-"};
        drain(empty);
        int[] found = new int[3], amounts = new int[3];
        Random rand = new Random(8767);
        for (int i=0; i<1000; i++) {
            MiningRegion s = new MiningRegion();
            MiningSurface.populate(s,rand);
            int[] n = {s.left.getOrDefault("log:0",0)+s.left.getOrDefault("log:2",0),
                s.left.getOrDefault("reeds",0),s.left.getOrDefault("clay",0)};
            for (int j=0;j<3;j++) if(n[j]>0) {found[j]++; amounts[j]+=n[j];}
        }
        for (int count : found) assert count>0 && count<1000;
        System.out.println(java.util.Arrays.toString(found)+" "+java.util.Arrays.toString(amounts)+" mining passed");
    }
}
