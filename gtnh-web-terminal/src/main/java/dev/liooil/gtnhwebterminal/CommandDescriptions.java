package dev.liooil.gtnhwebterminal;

import java.util.Locale;
import java.util.regex.Pattern;

import net.minecraft.command.ICommand;
import net.minecraft.entity.player.EntityPlayerMP;

/** Describes already authorized candidates. Never probe mod usage with a web-only sender. */
final class CommandDescriptions {
    private static final Pattern KEY = Pattern.compile("[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern CONTROL = Pattern.compile("[\\p{C}\\p{Z}\\s]+");
    private static final Pattern FORMAT = Pattern.compile("§.");

    private CommandDescriptions() {}

    static String describe(ICommand command, EntityPlayerMP live) {
        if (live == null) return web(WebCommand.of(command), command.getClass().getName());
        // The terminal only permits the list branch, regardless of the full mod's usage text.
        if ("appeng.server.AECommand".equals(command.getClass().getName())) return "AE2 子命令清单";
        String name;
        try {
            name = command.getCommandName();
            if (name == null) return "游戏内命令";
        } catch (RuntimeException | LinkageError ignored) { return "游戏内命令"; }
        try {
            String usage = clean(command.getCommandUsage(live), name);
            if (usage != null) return usage;
        } catch (RuntimeException | LinkageError ignored) {
            // An optional mod may not have a working usage provider. Keep the rest of the list.
        }
        String description = liveName(name);
        if (description != null) return description;
        WebCommand kind = WebCommand.of(command);
        return kind == null ? "游戏内命令" : web(kind, command.getClass().getName());
    }

    // Canonical names also cover registered aliases. These labels grant no access.
    static String liveName(String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "help": return "查看游戏命令与用法";
            case "time": return "调整世界时间";
            case "gamerule": return "查看或修改游戏规则";
            case "scoreboard": return "管理记分板和队伍";
            case "warp": return "查看或前往传送点";
            case "trophy": return "奖杯命令";
            case "tp": return "传送玩家";
            case "kill": return "结束角色生命";
            case "give": return "给予玩家物品";
            case "gamemode": return "切换游戏模式";
            case "spawn": return "返回出生点";
            case "home": return "返回家园";
            case "sethome": return "设置家园位置";
            case "back": return "返回上个位置";
            case "tpa": return "请求传送到玩家";
            case "tpaccept": return "接受传送请求";
            case "fly": return "切换飞行模式";
            case "nick": return "设置昵称";
            case "team": return "队伍管理";
            case "chunks": return "管理领地区块";
            case "op": return "授予管理员权限";
            case "deop": return "撤销管理员权限";
            case "stop": return "关闭服务器";
            case "difficulty": return "设置世界难度";
            case "defaultgamemode": return "设置默认游戏模式";
            case "toggledownfall": return "切换降雨状态";
            case "weather": return "设置天气";
            case "xp": return "调整玩家经验";
            case "effect": return "管理药水效果";
            case "enchant": return "为手持物品附魔";
            case "debug": return "启停性能分析";
            case "spawnpoint": return "设置个人重生点";
            case "setworldspawn": return "设置世界出生点";
            case "clear": return "清除背包物品";
            case "testfor": return "检查匹配的玩家";
            case "spreadplayers": return "分散传送玩家";
            case "playsound": return "向玩家播放音效";
            case "achievement": return "管理玩家成就";
            case "summon": return "生成实体";
            case "setblock": return "设置坐标处的方块";
            case "testforblock": return "检查指定方块";
            case "tellraw": return "发送格式化消息";
            case "save-off": return "关闭自动保存";
            case "ban-ip": return "封禁网络地址";
            case "pardon-ip": return "解除地址封禁";
            case "setidletimeout": return "设置闲置踢出时间";
            case "netstat": return "查看网络统计";
            case "publish": return "开放局域网联机";
            case "shuttle_tp": return "穿梭机传送";
            case "mothership_move": return "调整母舰航线";
            case "mothership_force_arrival": return "强制母舰抵达";
            case "angerprotection": return "调整仇恨保护";
            case "hunger": return "调整饥饿值";
            case "automagy": return "Automagy 研究与玩家管理";
            case "weaponwield": return "调整武器持用规则";
            case "dumpregistry": return "导出注册表";
            case "oredistribution": return "检查矿石分布";
            case "wandoops": return "撤销上次方块放置";
            case "bq_copyquests": return "复制任务进度";
            case "bq_admin": return "管理任务数据库";
            case "bq_user": return "玩家任务与进度";
            case "bqs_loot": return "管理战利品表";
            case "blimit": return "管理方块限制";
            case "/bloodmagic": return "血魔法灵魂网络";
            case "bogosorter": return "整理配置与提示";
            case "botania-share": return "分享植物魔法词典条目";
            case "botania-open": return "打开植物魔法词典";
            case "cofh": return "CoFH 服务器工具";
            case "dummycore.transfer": return "跨维度传送";
            case "emt_outputs": return "获取模组资料书";
            case "reloadserverconfigs": return "重载服务端配置";
            case "enderstorage": return "管理末影存储";
            case "lootbags": return "战利品袋操作";
            case "fill": return "批量填充方块";
            case "locate": return "定位世界结构";
            case "xu_killitems": return "批量清除掉落物";
            case "xu_killmobs": return "批量清除生物";
            case "xu_killliving": return "清除存活实体";
            case "xu_killxp": return "清除经验球";
            case "ssinvite": return "邀请进入空间站";
            case "ssnewowner": return "变更空间站所有者";
            case "ssuninvite": return "撤销空间站邀请";
            case "dimensiontp": return "星球选择与传送";
            case "gckeeploaded": return "管理维度常加载";
            case "gcinv": return "管理银河背包";
            case "gcenergyunits": return "调整能量单位";
            case "joinrace": return "加入太空竞赛";
            case "gcastrominer": return "管理自动采矿机";
            case "givetemplate": return "发放遗传模板";
            case "givesample": return "发放基因样本";
            case "dumpalleles": return "导出等位基因表";
            case "gregtech": return "格雷科技管理工具";
            case "sp": return "管理太空项目队伍";
            case "spm": return "管理太空项目进度";
            case "spaceproject": return "管理太空项目队伍";
            case "powerfails": return "查看或清除断电记录";
            case "summonruin": return "生成遗迹";
            case "prltf": return "导出配方";
            case "asteroid": return "小行星生成工具";
            case "dumpaspects": return "导出魔法要素";
            case "hazarditems": return "管理危险物品";
            case "customtooltips": return "自定义物品提示";
            case "customfuels": return "管理燃料规则";
            case "customdrops": return "管理掉落规则";
            case "blockstate": return "编辑方块属性";
            case "title": return "发送屏幕标题";
            case "guidenh": return "导入或放置结构";
            case "heeadmin": return "末地扩展管理";
            case "bacon": return "触发客户端事件";
            case "heedebug": return "末地扩展调试";
            case "hp": return "锚点和区块调试";
            case "holoinventory": return "管理全息物品栏";
            case "hesetwater": return "调整水电控制器水位";
            case "hedebug": return "水电模拟调试";
            case "leveluptool": return "升级手持工具";
            case "toolxp": return "调整手持工具经验";
            case "imadirtycheater": return "设置模组作弊状态";
            case "dumptools": return "导出工具列表";
            case "dumporedict": return "导出矿物词典";
            case "ic2": return "工业时代管理与调试";
            case "spawninfernal": return "生成特殊怪物";
            case "jmserver": return "JourneyMap 服务端管理";
            case "logisticspipes": return "物流管道与路由调试";
            case "lootgamesprofiler": return "战利品游戏性能分析";
            case "lootgames": return "管理战利品游戏配置";
            case "state": return "修改目标方块属性";
            case "itemeditor": return "编辑物品";
            case "flimflam": return "对目标施加随机事件";
            case "luck": return "查询或修改幸运值";
            case "ob_inventory": return "存储或还原背包";
            case "oc_debugnanomachines": return "调试纳米机控制器";
            case "oc_nanomachines": return "查看纳米机状态";
            case "oc_profilenetwork": return "分析电脑网络性能";
            case "oc_preventdisassembling": return "禁止拆解手持物";
            case "oc_renderwirelessnetwork": return "设置无线网络显示";
            case "oc_spawncomputer": return "生成电脑";
            case "oc_debugwhitelist": return "管理调试卡白名单";
            case "oc_senddebugmessage": return "发送网络调试消息";
            case "om_config_s": return "管理服务端配置";
            case "om_source_s": return "查询模组来源";
            case "omtchangeowner": return "更换炮塔所有者";
            case "opis_chunk": return "分析区块耗时";
            case "opis_delay": return "设置性能采样间隔";
            case "opis_start": return "开始性能采样";
            case "opis_stop": return "停止性能采样";
            case "opis_te": return "分析方块实体";
            case "opis_ticks": return "设置性能分析时长";
            case "opis_ent": return "分析实体耗时";
            case "opis_kill": return "移除指定实体";
            case "opis_killall": return "批量移除实体";
            case "opis_reset": return "清空性能统计";
            case "opis_enttrace": return "跟踪实体";
            case "opis": return "打开性能分析界面";
            case "opis_addpriv": return "授予性能分析权限";
            case "opis_rmpriv": return "移除性能分析权限";
            case "pspace": return "管理私人维度";
            case "randomthings": return "月相和物品管理";
            case "exitspectre": return "离开幽灵维度";
            case "roguelike": return "管理地牢生成";
            case "speed": return "调整飞行速度";
            case "my_settings": return "打开个人设置";
            case "reload": return "重载服务器配置";
            case "shutdown": return "安排服务器关闭";
            case "pause_when_empty": return "设置空服暂停";
            case "inv": return "查看或编辑玩家背包";
            case "setwarp": return "设置公共传送点";
            case "delwarp": return "删除公共传送点";
            case "delhome": return "删除家园位置";
            case "tpl": return "传送到历史位置";
            case "trash_can": return "打开垃圾桶";
            case "kickme": return "主动断开游戏连接";
            case "ranks": return "管理角色和权限";
            case "heal": return "恢复玩家状态";
            case "killall": return "批量移除指定实体";
            case "nbtedit": return "编辑目标 NBT";
            case "dump_chunkloaders": return "导出常加载区块";
            case "nickfor": return "设置其他玩家昵称";
            case "backup": return "管理服务器备份";
            case "rtp": return "随机传送";
            case "god": return "切换无敌模式";
            case "rec": return "切换录制状态";
            case "dump_permissions": return "导出权限规则";
            case "dump_stats": return "导出或清理统计";
            case "vanish": return "切换隐身状态";
            case "seek_block": return "搜索附近方块";
            case "pregen": return "预生成区块";
            case "transfer": return "切换服务器";
            case "spark": return "服务器性能诊断";
            case "spiceoflife": return "管理饮食记录";
            case "foodlist": return "查看饮食记录";
            case "stevesaddons": return "管理器操作与调试";
            case "sl_channel": return "设置物品频道";
            case "sl_registry_debug": return "查看注册表调试信息";
            case "tasknh": return "查看或管理队伍任务";
            case "thaumcraft": return "神秘时代研究与玩家管理";
            case "alterrate": return "调整灵魂火盆速率";
            case "thaumicmachina": return "施法器增强管理";
            case "setcroptendency": return "调整目标作物属性";
            case "maxresearch": return "批量授予研究";
            case "iskamiunlocked": return "查看神秘研究解锁状态";
            case "tmech_blockinfo": return "查询目标方块信息";
            case "loot": return "管理战利品生成";
            case "tfprogress": return "管理暮色森林进度";
            case "vending": return "管理售货机";
            case "vn_banner": return "生成旗帜";
            case "dumphandlers": return "导出模组处理器";
            case "warptheory": return "查询或清除扭曲";
            case "chant": return "施放仪式法术";
            case "freq": return "管理无线频率";
            case "yamcore": return "发送交互消息";
            case "minetweaker": return "脚本管理与重载";
            case "salisarcana-create-node": return "生成灵气节点";
            case "salisarcana-forget-aspect": return "遗忘要素";
            case "salisarcana-forget-research": return "遗忘研究";
            case "salisarcana-forget-scanned": return "删除扫描记录";
            case "salisarcana-infusion-symmetry": return "检查注魔祭坛对称性";
            case "salisarcana-list-research": return "查看研究列表";
            case "salisarcana-update-node": return "修改灵气节点";
            case "salisarcana-upgrade-focus": return "升级法杖核心";
            default: return null;
        }
    }

    private static String clean(String raw, String name) {
        if (raw == null || raw.length() > 512) return null;
        String value = plain(raw);
        if (KEY.matcher(value).matches()) value = plain(GtnhI18n.name(value));
        if (ChatService.sensitive(value) || value.indexOf('\\') >= 0 || value.contains("://")) return null;
        // A single leading slash on the canonical command is syntax. Reject other path-like text.
        String command = value.startsWith("/") ? value.substring(1) : value;
        if (command.equalsIgnoreCase(name)) return null;
        if (command.regionMatches(true, 0, name + " ", 0, name.length() + 1))
            value = command.substring(name.length() + 1).trim();
        if (value.length() < 2 || value.length() > 24 || value.contains("/") || value.contains("..")
            || value.contains("%s") || KEY.matcher(value).matches() || !ChatService.valid(value)) return null;
        if (value.matches(".*[\\u4e00-\\u9fff].*")) return value;
        return value.length() <= 21 ? "用法 " + value : null;
    }

    private static String plain(String text) {
        return CONTROL.matcher(FORMAT.matcher(text).replaceAll("")).replaceAll(" ").trim();
    }

    static String web(WebCommand kind, String type) {
        switch (kind) {
            case HELP: return "查看网页命令与用法";
            case LIST: return "查看游戏和网页在线玩家";
            case TIME: return "查询主世界时间";
            case RULE: return "查看游戏规则";
            case SCORE: return "查看公开记分板";
            case SEED: return "查看世界种子";
            case ME: return "公开动作发言";
            case SAY: return "发送全服公告";
            case TELL: return "私聊在线玩家";
            case KICK: return "踢出在线玩家";
            case BAN: return "封禁玩家";
            case PARDON: return "解除玩家封禁";
            case BANLIST: return "查看玩家封禁名单";
            case WHITELIST: return "查看或管理白名单";
            case SAVE: return "立即保存全部世界";
            case SAVE_ON: return "开启自动保存";
            case TPS: case FORGE: return "查询服务器刻耗时与 TPS";
            case ENTITY_IDS: return "搜索已注册的实体 ID";
            case SCORE_INFO: return "查询玩家公开分数";
            case GUIDE: return "GuideNH 指南列表与搜索";
            case NAMES: return "按类别生成随机名称";
            case PREREQS: return "查询研究前置条件";
            case MOTHERSHIP: return "查看母舰信息";
            default: break;
        }
        // Some implementations have several aliases. Match the registered type, not the spelling.
        switch (type) {
            case "serverutils.command.CmdMute": return "禁言在线玩家";
            case "serverutils.command.CmdUnmute": return "解除玩家禁言";
            case "glowredman.amazingtrophies.CommandTrophy": return "已注册奖杯目录";
            case "appeng.server.AECommand": return "AE2 子命令清单";
            case "serverutils.command.tp.CmdWarp": return "传送点清单";
            case "rwg.commands.RwgBiomeListsCommand": return "查看 RWG 群系列表";
            case "rwg.commands.RwgNoiseCommand":
            case "rwg2.commands.RwgNoiseCommand": return "查看 RWG 噪声配置";
            case "org.embeddedt.archaicfix.CommandDebugUpdateQueue": return "查看更新队列";
            case "com.sinthoras.hydroenergy.server.commands.HECommandListControllers": return "查看水电控制器列表";
            case "kubatech.commands.CommandHandler": return "KubaTech 帮助";
            case "com.kuba6000.mobsinfo.command.CommandHandler": return "MobsInfo 帮助";
            case "mods.railcraft.common.commands.RootCommand": return "Railcraft 帮助";
            case "buildcraft.core.lib.commands.RootCommand": return "BuildCraft 版本与帮助";
            case "forestry.core.commands.RootCommand": return "Forestry 版本与帮助";
            case "rwg.commands.RwgBugInfoCommand":
            case "rwg2.commands.RwgBugInfoCommand": return "查看 RWG 问题反馈指引";
            case "serverutils.command.CmdMotd": return "查看服务器公告";
            case "serverutils.command.CmdShutdownTime": return "查看自动关服时间";
            case "serverutils.command.CmdLeaderboard": return "查看排行榜目录";
            case "mcp.mobius.opis.commands.server.CommandAmountEntities": return "查看实体数量统计";
            case "mcp.mobius.opis.commands.server.CommandHelp": return "Opis 命令帮助";
            case "flaxbeard.thaumicexploration.commands.CommandCheckWarp": return "查看自身永久扭曲值";
            case "dev.rndmorris.salisarcana.common.commands.HelpCommand": return "Salis Arcana 帮助";
            default: return "网页可用命令";
        }
    }
}
