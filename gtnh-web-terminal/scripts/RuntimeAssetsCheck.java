package dev.liooil.gtnhwebterminal;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/** No FML bootstrap. The optional argument is a read-only GTNH runtime root for coverage checks. */
public final class RuntimeAssetsCheck {
    static byte[] image(int rgb) throws Exception {
        var image = new BufferedImage(16,16,BufferedImage.TYPE_INT_RGB);
        image.setRGB(4,4,rgb);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image,"PNG",out);
        return out.toByteArray();
    }
    static void entry(ZipOutputStream zip, String name, byte[] data) throws Exception {
        zip.putNextEntry(new ZipEntry("assets/"+name));
        zip.write(data);
        zip.closeEntry();
    }
    static void file(Path root,String name,byte[] data) throws Exception {
        var dst=root.resolve(name);
        Files.createDirectories(dst.getParent());
        Files.write(dst,data);
    }
    static byte[] text(String s) {return s.getBytes(StandardCharsets.UTF_8);}
    static void fixture() throws Exception {
        ImageIO.setUseCache(false);
        Path root=Files.createTempDirectory(Path.of(System.getProperty("java.io.tmpdir")),"gtweb-assets-").toRealPath();
        Path mod=root.resolve("fixture.jar"), pack=root.resolve("pack"), tx=root.resolve("client");
        byte[] gray=image(0x888888), red=image(0xff0000);
        String item="sample/textures/items/test.png", fallback="sample/textures/blocks/test.png";
        String tint="gregtech/textures/items/materialicons/TEST/test.png";
        try(var zip=new ZipOutputStream(Files.newOutputStream(mod))) {
            entry(zip,item,red); entry(zip,fallback,gray); entry(zip,tint,gray);
            entry(zip,"sample/textures/blocks/broken.png",text("garbage"));
            entry(zip,"sample/textures/blocks/huge.png",new byte[AssetIndex.PNG_LIMIT+1]);
            entry(zip,"sample/textures/items/../bad.png",gray);
            entry(zip,"sample/textures/secret/a.png",gray);
            entry(zip,"sample/lang/en_us.lang",text("\ufeffname=English\r\n#ignored=0\nkeep=1\nkeep=a=b\n no trim =yes\n"));
            entry(zip,"sample/lang/zh_CN.lang",text("name=模块\nbase=甲\n"));
        }
        file(pack,"assets/"+item,gray); file(pack,"assets/"+fallback,text("bad"));
        file(pack,"assets/demo/lang/zh_cn.lang",text("name=覆盖\nextra=补充\n"));
        file(pack,"assets/demo/lang/en_US.lang",new byte[]{(byte)0xc0,(byte)0xaf});
        file(tx,"config/txloader/forceload/demo/lang/zh_CN.lang",text("name=优先\nline=初\n"));
        file(tx,"config/txloader/load/demo/lang/zh_CN.lang",text("line=末\n"));
        file(tx,"GregTech_zh_CN.lang",text("forbidden=1"));
        byte[] zh=text("vanilla=对象\n");
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(zh));
        String object="objects/"+hash.substring(0,2)+"/"+hash;
        file(root,object,zh);
        file(root,"indexes/1.7.10.json",text("{\"objects\":{\"minecraft/lang/zh_CN.lang\":{\"size\":"+zh.length+",\"hash\":\""+hash+"\"}}}"));
        Path instance=root.resolve("instances/Test/.minecraft");
        file(instance,"config/txloader/load/demo/lang/zh_CN.lang",text("inGame=本地\n"));
        file(instance,"GregTech_zh_CN.lang",text("forbidden=1"));
        file(root,"assets/"+object,zh);
        file(root,"assets/indexes/1.7.10.json",Files.readAllBytes(root.resolve("indexes/1.7.10.json")));
        Path vanilla=root.resolve("libraries/com/mojang/minecraft/1.7.10/minecraft-1.7.10-client.jar");
        Files.createDirectories(vanilla.getParent());
        try(var zip=new ZipOutputStream(Files.newOutputStream(vanilla))) {
            entry(zip,"minecraft/textures/items/apple.png",red);
            entry(zip,"minecraft/textures/blocks/dirt.png",gray);
            entry(zip,"minecraft/lang/en_US.lang",text("vanilla=English\n"));
        }
        try(var index=new AssetIndex()) {
            var detected=RuntimeAssets.configure(index,List.of(mod),instance.toFile());
            var labels=new AssetLanguages().load(index,"zh_CN",detected);
            assert index.textures.containsKey("minecraft/textures/items/apple.png");
            assert "本地".equals(labels.get("inGame")) && !labels.containsKey("forbidden");
            assert "对象".equals(labels.get("vanilla"));
        }
        assert Config.assets.isEmpty() && System.getProperty("gtweb.launcherRoot")==null;
        System.out.println("PASS automatic Prism instance, vanilla archive, object store and txloader");
        Config.assets.setProperty("clientDir",tx.toString());
        System.setProperty("gtweb.minecraftAssets",root.toString());
        System.setProperty("gtweb.resourcePacks",pack+File.pathSeparator+root.resolve("missing.zip"));
        System.setProperty("gtweb.minecraftClientJar",mod.toString()); // missing markers
        for (boolean override:new boolean[]{false,true}) {
            System.setProperty("gtweb.packMode",override?"override":"fill");
            var index=new AssetIndex();
            var objects=RuntimeAssets.configure(index,List.of(mod),instance.toFile());
            assert index.textures.size()==4 : index.textures.keySet();
            var en=new AssetLanguages().load(index,"en_US",objects);
            var cn=new AssetLanguages().load(index,"zh_CN",objects);
            assert en.get("name").equals("English") && !en.containsKey("extra") && !en.containsKey("#ignored");
            assert cn.get("keep").equals("a=b") && cn.get(" no trim ").equals("yes");
            assert cn.get("name").equals(override?"覆盖":"优先") && cn.get("base").equals("甲") && cn.get("line").equals("末");
            assert cn.get("extra").equals("补充") && !cn.containsKey("forbidden") && cn.get("vanilla").equals("对象");
            try(var store=new TextureStore(index,override?0:1)) {
                assert store.cachedBytes()==0;
                assert !store.gray(tint);
                assert Arrays.equals(store.texture(tint),gray) && store.gray(tint);
                assert Arrays.equals(store.texture(item),override?gray:red);
                assert Arrays.equals(store.texture(fallback),gray);
                assert store.texture("sample/textures/blocks/broken.png")==null;
                assert (store.cachedBytes()==0)==override;
                for (var bad:List.of("/abs","a//b","../bad","a/./b","a\\b","C:/x","a/%252e%252e/","a\0b"))
                    assert !AssetIndex.safe(bad) && store.texture(bad)==null : bad;
            }
        }
        var objects=new MinecraftObjects(root);
        file(root,object,new byte[zh.length]);
        assert objects.read("minecraft/lang/zh_CN.lang")==null;
        file(root,"indexes/1.7.10.json",text("invalid"));
        try {new MinecraftObjects(root);throw new AssertionError("bad index");} catch(java.io.IOException expected) {}
        for(String key:List.of("minecraftAssets","minecraftClientJar","resourcePacks","packMode")) System.clearProperty("gtweb."+key);
        Config.assets.clear();
        try(var empty=new AssetIndex()) {
            assert RuntimeAssets.configure(empty,List.of())==null;
            assert !new AssetLanguages().load(empty,"zh_CN",null).containsKey("keep");
        }
        System.out.println("PASS synthetic archive/directory, fallback, overlays, UTF-8, path checks, limits, gray, cache, object integrity");
    }

    static String id(com.google.gson.JsonObject row, String kind) {
        var data=java.nio.ByteBuffer.allocate(16);
        for (String part:List.of("High","Low")) data.putLong(row.get(kind+"ID"+part+":4").getAsLong());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data.array());
    }
    static void quests(Path root,Map<String,String> cn,boolean client) throws Exception {
        var db=new com.google.gson.JsonParser().parse(Files.readString(root.resolve(
            "terminal-import-8767/GTIdleTrial/betterquesting/QuestDatabase.json"))).getAsJsonObject();
        var first=db.getAsJsonObject("questLines:9").getAsJsonObject("0:10");
        Set<String> firstIds=new HashSet<>();
        firstIds.add("questLine"+id(first,"questLine"));
        for(var item:first.getAsJsonObject("quests:9").entrySet()) firstIds.add("quest"+id(item.getValue().getAsJsonObject(),"quest"));
        int all=0, hits=0, chapter=0, local=0;
        for(String kind:List.of("quest","questLine")) {
            for(var entry:db.getAsJsonObject(kind.equals("quest")?"questDatabase:9":"questLines:9").entrySet()) {
                var row=entry.getValue().getAsJsonObject();
                String code=id(row,kind);
                var props=row.getAsJsonObject("properties:10").getAsJsonObject("betterquesting:10");
                for(String suffix:List.of("name","desc")) {
                    if(props.get(suffix+":8").getAsString().isEmpty()) continue;
                    String key="betterquesting."+kind.toLowerCase(Locale.ROOT)+"."+code+"."+suffix;
                    boolean found=!cn.getOrDefault(key,"").isBlank();
                    all++; if(found) hits++;
                    if(firstIds.contains(kind+code)) { chapter++; if(found) local++; }
                }
            }
        }
        System.out.printf("BQ nonempty fields %d/%d, chapter %d/%d%n",hits,all,local,chapter);
        assert chapter==94 && all==7681 && local==(client?chapter:0) && hits==(client?all:0);
    }

    static void audit(Path root) throws Exception {
        List<Path> mods;
        try(var files=Files.list(root.resolve("terminal-import-8767/mods"))) {
            mods=files.filter(p->p.toString().endsWith(".jar") && !p.endsWith("gtnh-web-terminal.jar")).sorted().toList();
        }
        for(boolean client:new boolean[]{false,true}) {
            if(client) {
                Path launcher=root.resolve("Prism-Portable");
                System.setProperty("gtweb.launcherRoot",launcher.toString());
                System.setProperty("gtweb.clientDir",launcher.resolve("instances/GTNH-2.9.3/.minecraft").toString());
            }
            var index=new AssetIndex();
            var objects=RuntimeAssets.configure(index,mods);
            var en=new AssetLanguages().load(index,"en_US",objects);
            var cn=new AssetLanguages().load(index,"zh_CN",objects);
            int hits=0;
            quests(root,cn,client);
            List<String> names=new ArrayList<>();
            String blocks="log_oak log_birch gravel reeds sand dirt clay water_still cobblestone stone planks_oak glass glowstone crafting_table_top crafting_table_side crafting_table_front furnace_top furnace_side furnace_front_off furnace_front_on cauldron_top cauldron_side cauldron_inner cauldron_bottom grass_top grass_side grass_side_overlay torch_on";
            for(String block:blocks.split(" ")) names.add("blocks/"+block);
            for(int i=0;i<10;i++)names.add("blocks/destroy_stage_"+i);
            for(String chest:List.of("normal","normal_double","trapped","trapped_double")) names.add("entity/chest/"+chest);
            try(var store=new TextureStore(index,16)) {
                for(String name:names)if(store.texture("minecraft/textures/"+name+".png")!=null) hits++;
                var bq=cn.keySet().stream().filter(k->k.startsWith("betterquesting.quest")&&(k.endsWith(".desc")||k.endsWith(".name"))).count();
                var gt=index.textures.keySet().stream().filter(k->k.startsWith("gregtech/textures/items/materialicons/")).count();
                System.out.printf("client=%s sources=%d indexed=%d material=%d fixed=%d/42 en=%d zh=%d BQ=%d skipped=%d cached=%d%n",
                    client,mods.size(),index.textures.size(),gt,hits,en.size(),cn.size(),bq,index.skipped,store.cachedBytes());
                assert hits==(client?42:0) && gt==4353 && en.containsKey("item.apple.name");
                if(client) assert bq>=7681 && !en.get("item.apple.name").equals(cn.get("item.apple.name"));
            }
        }
    }
    public static void main(String[] args) throws Exception {
        fixture();
        if(args.length>0) audit(Path.of(args[0]));
    }
}
