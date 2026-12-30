package ru.glitchless.serverlocalization.lang;

import com.sun.net.httpserver.HttpServer;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.IFMLSidedHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.launchwrapper.Launch;
import net.minecraft.launchwrapper.LaunchClassLoader;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.StatCollector;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import ru.glitchless.serverlocalization.ServerLocalization;
import ru.glitchless.serverlocalization.chat.ChatTranslationResolver;
import ru.glitchless.serverlocalization.config.ServerLocalizationConfig;
import ru.glitchless.serverlocalization.utils.HttpUtils;

import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Offline checks against the real compiled Minecraft classes; no world or server is started. */
public final class LocalizationRegressionTest {
    private static final Logger LOGGER = LogManager.getLogger("LocalizationRegressionTest");
    private static final Side[] SIDE = { Side.SERVER };
    private static int assertions;

    public static void main(String[] args) throws Exception {
        // FML's ModClassLoader requires its classes to be loaded by the legacy launch wrapper.
        if (!(LocalizationRegressionTest.class.getClassLoader() instanceof LaunchClassLoader)) {
            String[] paths = System.getProperty("java.class.path").split(java.io.File.pathSeparator);
            URL[] urls = new URL[paths.length];
            for (int i = 0; i < paths.length; i++) {
                urls[i] = new java.io.File(paths[i]).toURI().toURL();
            }
            try (LaunchClassLoader loader = new LaunchClassLoader(urls)) {
                loader.addClassLoaderExclusion("com.sun.net.httpserver.");
                Launch.classLoader = loader;
                Launch.blackboard = new java.util.HashMap<>();
                Thread.currentThread().setContextClassLoader(loader);
                loader.loadClass(LocalizationRegressionTest.class.getName())
                        .getMethod("main", String[].class).invoke(null, (Object) args);
            }
            return;
        }
        Loader.injectData("7", "10", "99", "99", "1.7.10", "9.05", new java.io.File("."), Collections.emptyList());
        Field delegate = FMLCommonHandler.class.getDeclaredField("sidedDelegate");
        delegate.setAccessible(true);
        Object previous = delegate.get(FMLCommonHandler.instance());
        delegate.set(FMLCommonHandler.instance(), Proxy.newProxyInstance(
                IFMLSidedHandler.class.getClassLoader(), new Class<?>[] { IFMLSidedHandler.class },
                (proxy, method, arguments) -> "getSide".equals(method.getName()) ? SIDE[0] : null));
        try {
            parserAndInjection();
            sourceSelection();
            industrialCraftAndConfigRoot();
            formatCorrections();
            uplinkBoundarySamples();
            chatComponents();
            downloadCache();
            clientBoundary();
            System.out.println("LocalizationRegressionTest: " + assertions + " assertions passed");
        } finally {
            delegate.set(FMLCommonHandler.instance(), previous);
        }
    }

    private static void parserAndInjection() throws Exception {
        Map<String, String> parsed = LanguageFileReader.read(new StringReader(
                "\uFEFF#comment\nkey:with spaces= value=more\\n\\u4e2d\\\nnext=second\nbad line\n"));
        equal(" value=more\\n\\u4e2d\\", parsed.get("key:with spaces"));
        equal("second", parsed.get("next"));
        equal(2, parsed.size());
        Map<String, String> input = new LinkedHashMap<>();
        input.put("entity.Thaumcraft.EldritchWarden.name", "%d典狱官%s");
        input.put("entity.Thaumcraft.CultistLeader.name", "%d血腥主教%s");
        input.put("info.cofh.command.killall.success", "已清除%d个实体. (%s)");
        input.put("qa.numeric", "%2$d %3$.2f %,d %%");
        StringTranslateHelper.injectTranslations(input, LOGGER);
        equal("A典狱官B", String.format(StatCollector.translateToLocal(
                "entity.Thaumcraft.EldritchWarden.name"), "A", "B"));
        equal("A血腥主教B", String.format(StatCollector.translateToLocal(
                "entity.Thaumcraft.CultistLeader.name"), "A", "B"));
        equal("已清除40个实体. (test)", new ChatComponentTranslation(
                "info.cofh.command.killall.success", 40, "test").getUnformattedText());
        equal("%2$s %3$s %,d %%", StatCollector.translateToLocal("qa.numeric"));
        equal("%d典狱官%s", input.get("entity.Thaumcraft.EldritchWarden.name"));
        equal(StatCollector.translateToLocal("qa.numeric"), StatCollector.translateToFallback("qa.numeric"));
        Properties properties = new Properties();
        properties.setProperty("qa.properties", "%1$d");
        StringTranslateHelper.injectProperties(properties, LOGGER);
        equal("%1$s", StatCollector.translateToLocal("qa.properties"));
        equal("%1$s", StatCollector.translateToFallback("qa.properties"));

        StringTranslateHelper.injectTranslations(Collections.singletonMap("qa.cached", "before %s"), LOGGER);
        ChatComponentTranslation cached = new ChatComponentTranslation("qa.cached", "arg");
        equal("before arg", cached.getUnformattedText());
        long before = StatCollector.getLastTranslationUpdateTimeInMilliseconds();
        StringTranslateHelper.injectTranslations(Collections.singletonMap("qa.cached", "after %s"), LOGGER);
        check(StatCollector.getLastTranslationUpdateTimeInMilliseconds() > before, "timestamp must change");
        equal("after arg", cached.getUnformattedText());
    }

    private static void sourceSelection() throws Exception {
        Path root = Files.createTempDirectory("localization-source-");
        try {
            Path lang = Files.createDirectories(root.resolve("assets/not_the_mod_id/lang"));
            Files.write(lang.resolve("en_US.lang"), "qa.source=English\nqa.english.only=English".getBytes(StandardCharsets.UTF_8));
            Files.write(lang.resolve("zh_CN.lang"), "qa.source=中文".getBytes(StandardCharsets.UTF_8));
            OtherModChanger changer = new OtherModChanger();
            check(changer.loadLanguageFromSource(root.toFile(), "different_mod_id", "zh_CN", LOGGER), "directory target");
            equal("中文", StatCollector.translateToLocal("qa.source"));
            equal("qa.english.only", StatCollector.translateToLocal("qa.english.only"));
            check(!changer.loadLanguageFromSource(root.toFile(), "different_mod_id", "fr_FR", LOGGER), "no directory fallback");

            Path jar = root.resolve("test.jar");
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
                for (String[] entry : new String[][] {
                        { "assets/other/lang/zh_CN.lang", "qa.jar=中文" },
                        { "assets/other/lang/ja_JP.lang", "qa.jar=日本語" },
                        { "assets/second/lang/ZH_cn.lang", "qa.second=second" } }) {
                    zip.putNextEntry(new ZipEntry(entry[0]));
                    zip.write(entry[1].getBytes(StandardCharsets.UTF_8));
                    zip.closeEntry();
                }
            }
            check(changer.loadLanguageFromSource(jar.toFile(), "different_mod_id", "zh_CN", LOGGER), "jar target");
            equal("中文", StatCollector.translateToLocal("qa.jar"));
            equal("second", StatCollector.translateToLocal("qa.second"));
            check(!changer.loadLanguageFromSource(jar.toFile(), "different_mod_id", "fr_FR", LOGGER), "no jar fallback");
        } finally {
            removeTemporaryTree(root);
        }
    }

    private static void industrialCraftAndConfigRoot() throws Exception {
        Path root = Files.createTempDirectory("localization-ic2-");
        java.io.File previous = ServerLocalizationConfig.configDirectory;
        java.io.File overrides = ServerLocalizationConfig.overridesDirectory;
        Field home = cpw.mods.fml.relauncher.FMLInjectionData.class.getDeclaredField("minecraftHome");
        home.setAccessible(true);
        Object previousHome = home.get(null);
        try {
            home.set(null, root.toFile());
            Path props = Files.createDirectories(root.resolve("ic2/lang")).resolve("zh_CN.properties");
            Files.write(props, ("itemCellEmpty=空单元\nachievement.qa=成就\nitemGroup.qa=物品组\n"
                    + "death.qa=击败\nqa.str=煤\\=炭 %d\n").getBytes(StandardCharsets.UTF_8));
            Path other = Files.createDirectories(root.resolve("assets/ic2/lang")).resolve("zh_CN.lang");
            Files.write(other, "ic2.qa.rotor=转子".getBytes(StandardCharsets.UTF_8));
            try (java.net.URLClassLoader resources = new java.net.URLClassLoader(new URL[] { root.toUri().toURL() }, null)) {
                check(!IC2LangChanger.load(resources, "de_DE", LOGGER), "no unintended language fallback");
                check(IC2LangChanger.load(resources, "zh_cn", LOGGER), "IC2 native path and locale case");
                equal("空单元", StatCollector.translateToLocal("ic2.itemCellEmpty"));
                equal("空单元", StatCollector.translateToFallback("ic2.itemCellEmpty"));
                equal("成就", StatCollector.translateToLocal("achievement.qa"));
                equal("物品组", StatCollector.translateToLocal("itemGroup.qa"));
                equal("击败", StatCollector.translateToLocal("death.qa"));
                equal("煤=炭 %s", StatCollector.translateToLocal("ic2.qa.str"));
                Files.delete(props);
                check(!IC2LangChanger.load(resources, "zh_CN", LOGGER), "GT additions cannot stand in for IC2");
            }
            new OtherModChanger().loadLanguageFromSource(root.toFile(), "gregtech", "zh_CN", LOGGER);
            equal("转子", StringTranslateHelper.chatTemplate("ic2.qa.rotor"));
            Path cfg = Files.createDirectories(root.resolve("custom-forge"));
            ServerLocalizationConfig.init(cfg.resolve("serverlocalization.cfg").toFile());
            equal(cfg.resolve("serverlocalization/overrides").toFile(), ServerLocalizationConfig.overridesDirectory);
            for (String layer : Arrays.asList("load", "forceload")) {
                Path lang = Files.createDirectories(cfg.resolve("txloader/" + layer + "/ic2/lang"));
                Files.write(lang.resolve("zh_CN.lang"), ("ic2.itemCellEmpty=" + layer).getBytes(StandardCharsets.UTF_8));
            }
            new TxLoaderChanger().changeLanguage(LOGGER, "zh_CN");
            equal("forceload", StringTranslateHelper.chatTemplate("ic2.itemCellEmpty"));
            Files.createDirectories(cfg.resolve("GTNewHorizons"));
            Files.write(cfg.resolve("GTNewHorizons/GregTech_zh_CN.lang"), "S:qa.root=自定义目录".getBytes(StandardCharsets.UTF_8));
            new GTNHLocalization().changeLanguage(LOGGER, "zh_CN");
            equal("自定义目录", StatCollector.translateToLocal("qa.root"));
        } finally {
            home.set(null, previousHome);
            ServerLocalizationConfig.configDirectory = previous;
            ServerLocalizationConfig.overridesDirectory = overrides;
            removeTemporaryTree(root);
        }
    }

    private static void formatCorrections() throws Exception {
        Path root = Files.createTempDirectory("localization-overrides-");
        try {
            Path directory = root.resolve("config/serverlocalization/overrides");
            Map<String, String> broken = new LinkedHashMap<>();
            broken.put("commands.network.syphon.success", "从 %s 处成功抽取 %d LP.");
            broken.put("commands.network.add.success", "为 %s 成功添加 %d LP.");
            broken.put("commands.soulnetwork.subtract.success", "成功从 %s 的灵魂网络中减去 %dLP !");
            broken.put("salisarcana:command.forget-aspect.success", "§9成功：§r %s的要素列表中有%d个要素被变更");
            for (String verb : Arrays.asList("transferred", "received")) {
                broken.put("GT5U.infodata.wormhole_generator." + verb,
                        "%s仓（%sA %s）在最近%s秒内" + (verb.equals("transferred") ? "传输" : "接收")
                                + "了§b%s§fEU（相当于%sA），效率为%s%%");
            }
            broken.put("qa.unrelated.untouched", "无关条目 %s 保持不变");
            Map<String, String> corrected = LanguageFormatCorrections.loadCorrections(directory, "zh_CN", broken, LOGGER);
            equal(6, corrected.size());
            check(!corrected.containsKey("qa.unrelated.untouched"), "unrelated key must not be rewritten");
            Path defaults = directory.resolve("00-defaults.json");
            check(Files.isRegularFile(defaults), "first directory creation exports bundled defaults");
            byte[] originalFile = Files.readAllBytes(defaults);
            Map<String, String> normalized = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : broken.entrySet()) {
                normalized.put(entry.getKey(), StringTranslateHelper.normalizeFormat(entry.getValue()));
            }
            equal(corrected, LanguageFormatCorrections.loadCorrections(directory, "ZH_cn", normalized, LOGGER));
            equal(Collections.emptyMap(), LanguageFormatCorrections.loadCorrections(directory, "en_US", broken, LOGGER));
            Map<String, String> future = new LinkedHashMap<>(broken);
            future.put("commands.network.syphon.success", "custom %2$s %1$s");
            future.put("GT5U.infodata.wormhole_generator.transferred",
                    "%s仓（%,dA %s）在最近%d秒内传输了§b%,d§fEU（相当于%,dA），效率为%.3f%%");
            future.remove("commands.network.add.success");
            Map<String, String> guarded = LanguageFormatCorrections.loadCorrections(directory, "zh_CN", future, LOGGER);
            check(!guarded.containsKey("commands.network.syphon.success"), "future/user template preserved");
            equal(corrected.get("GT5U.infodata.wormhole_generator.transferred"),
                    guarded.get("GT5U.infodata.wormhole_generator.transferred"));
            check(!guarded.containsKey("commands.network.add.success"), "missing key not invented");
            check(Arrays.equals(originalFile, Files.readAllBytes(defaults)), "existing defaults never overwritten");

            StringTranslateHelper.injectTranslations(broken, LOGGER);
            LanguageFormatCorrections.apply("en_US", directory, LOGGER);
            equal("从 %s 处成功抽取 %s LP.", StatCollector.translateToLocal("commands.network.syphon.success"));
            long before = StatCollector.getLastTranslationUpdateTimeInMilliseconds();
            long fallbackBefore = fallbackTimestamp();
            LanguageFormatCorrections.apply("zh_CN", directory, LOGGER);
            check(StatCollector.getLastTranslationUpdateTimeInMilliseconds() > before, "override updates main timestamp");
            check(fallbackTimestamp() > fallbackBefore, "override updates fallback timestamp");
            // BloodMagic 3 rules + Salis Arcana 1 rule + unrelated key regression
            equal("从 player 处成功抽取 200 LP.", String.format(StatCollector.translateToLocal(
                    "commands.network.syphon.success"), 200, "player"));
            equal("为 alice 成功添加 350 LP.", String.format(StatCollector.translateToLocal(
                    "commands.network.add.success"), 350, "alice"));
            equal("成功从 bob 的灵魂网络中减去 500LP !", String.format(StatCollector.translateToLocal(
                    "commands.soulnetwork.subtract.success"), 500, "bob"));
            equal("§9成功：§r charlie的要素列表中有3个要素被变更", String.format(StatCollector.translateToLocal(
                    "salisarcana:command.forget-aspect.success"), 3, "charlie"));
            equal("无关条目 %s 保持不变", StatCollector.translateToLocal("qa.unrelated.untouched"));
            equal("无关条目 ok 保持不变", StatCollector.translateToLocalFormatted("qa.unrelated.untouched", "ok"));
            // GT5u 5.09.54.279 wormhole_generator transferred/received with 7 distinct arguments
            Object[] wormholeArgs = { "顶部", "16", "UV", "9,876,543", "12.5", "98.765", "5" };
            for (String verb : Arrays.asList("transferred", "received")) {
                String key = "GT5U.infodata.wormhole_generator." + verb;
                String action = verb.equals("transferred") ? "传输" : "接收";
                String expectedText = "顶部仓（16A UV）在最近5秒内" + action + "了§b9,876,543§fEU（相当于12.5A），效率为98.765%";
                String template = StatCollector.translateToLocal(key);
                equal(expectedText, String.format(java.util.Locale.ROOT, template, wormholeArgs));
                equal(expectedText, StatCollector.translateToLocalFormatted(key, wormholeArgs));
                IChatComponent resolved = ChatTranslationResolver.resolve(new ChatComponentTranslation(key, wormholeArgs));
                equal(expectedText, resolved.getUnformattedText());
                // Format failure fallback when the 7th positional argument is missing
                ChatComponentTranslation incomplete = new ChatComponentTranslation(
                        key, "顶部", "16", "UV", "9,876,543", "12.5", "98.765");
                check(ChatTranslationResolver.resolve(incomplete) == incomplete,
                        "wormhole format failure must preserve original ChatComponentTranslation");
                equal(template, StatCollector.translateToFallback(key));

                // 2.9.0 encoded numbers become strings on the scanner/chat wire.
                String legacy = "%s仓（%,dA %s）在最近%d秒内" + action + "了§b%,d§fEU（相当于%,dA），效率为%.3f%%";
                StringTranslateHelper.injectTranslations(Collections.singletonMap(key, legacy), LOGGER);
                LanguageFormatCorrections.apply("zh_CN", directory, LOGGER);
                equal(template, StatCollector.translateToFallback(key));
                equal(expectedText, StatCollector.translateToLocalFormatted(key, wormholeArgs));
                equal(expectedText, ChatTranslationResolver.resolve(new ChatComponentTranslation(key, wormholeArgs))
                        .getUnformattedText());
            }
            equal(corrected, LanguageFormatCorrections.loadCorrections(directory, "zh_CN", broken, LOGGER));
            Files.write(defaults, "{\"enabled\":false}".getBytes(StandardCharsets.UTF_8));
            equal(Collections.emptyMap(), LanguageFormatCorrections.loadCorrections(directory, "zh_CN", broken, LOGGER));
            equal("{\"enabled\":false}", new String(Files.readAllBytes(defaults), StandardCharsets.UTF_8));
            Files.delete(defaults);
            equal(Collections.emptyMap(), LanguageFormatCorrections.loadCorrections(directory, "zh_CN", broken, LOGGER));
            check(!Files.exists(defaults), "deleted defaults not restored in existing directory");
            externalRules(root.resolve("user-overrides"));
        } finally {
            removeTemporaryTree(root);
        }
    }

    private static void externalRules(Path directory) throws Exception {
        Files.createDirectories(directory);
        Map<String, String> snapshot = new LinkedHashMap<>();
        snapshot.put("qa.override", "original %s");
        snapshot.put("qa.after", "after");
        equal(Collections.emptyMap(), LanguageFormatCorrections.loadCorrections(directory, "zh_CN", snapshot, LOGGER));
        check(!Files.exists(directory.resolve("00-defaults.json")), "precreated empty directory remains empty");
        Files.write(directory.resolve("01-broken.json"), "{".getBytes(StandardCharsets.UTF_8));
        com.google.gson.JsonObject missingExpected = rule("zh_CN", "qa.override", "original %d", "bad");
        missingExpected.remove("expected");
        com.google.gson.JsonObject wrongType = rule("zh_CN", "qa.override", "original %d", "bad");
        wrongType.addProperty("expected", 1);
        writeRules(directory.resolve("10-first.json"),
                rule("zh_CN", "qa.override", "original %d", "first"), missingExpected, wrongType,
                com.google.gson.JsonNull.INSTANCE,
                rule("en_US", "qa.override", "original %d", "other locale"),
                rule("zh_CN", "qa.missing", "original", "invented"),
                rule("zh_CN", "qa.after", "after", "valid after malformed entries"));
        writeRules(directory.resolve("99-local.json"),
                rule("zh_CN", "qa.override", "original %d", "second"),
                rule("zh_CN", "qa.override", "original %d", "third %1$.3f"));
        Files.write(directory.resolve("ignored.txt"), "broken".getBytes(StandardCharsets.UTF_8));
        Files.write(directory.resolve("zz-disabled.json"), "{\"enabled\":false}".getBytes(StandardCharsets.UTF_8));
        Map<String, String> corrections = LanguageFormatCorrections.loadCorrections(directory, "zh_CN", snapshot, LOGGER);
        equal("third %1$.3f", corrections.get("qa.override"));
        equal("valid after malformed entries", corrections.get("qa.after"));
        equal(2, corrections.size());
        equal("original %s", snapshot.get("qa.override"));
        // A new process needs no recompile: loading again reads edits/new files from disk.
        writeRules(directory.resolve("zzz-added.json"), rule("zh_CN", "qa.override", "original %d", "edited %1$,d"));
        equal("edited %1$,d", LanguageFormatCorrections.loadCorrections(directory, "zh_CN", snapshot, LOGGER).get("qa.override"));
        snapshot.put("qa.override", "future upstream repair");
        check(!LanguageFormatCorrections.loadCorrections(directory, "zh_CN", snapshot, LOGGER).containsKey("qa.override"),
                "all files guard against future upstream changes");
        Path clientDirectory = directory.resolve("client-only");
        SIDE[0] = Side.CLIENT;
        try {
            LanguageFormatCorrections.apply("zh_CN", clientDirectory, LOGGER);
            check(!Files.exists(clientDirectory), "client does not read/export override files");
        } finally {
            SIDE[0] = Side.SERVER;
        }
    }

    private static com.google.gson.JsonObject rule(String locale, String key, String expected, String replacement) {
        com.google.gson.JsonObject rule = new com.google.gson.JsonObject();
        rule.addProperty("locale", locale);
        rule.addProperty("key", key);
        rule.addProperty("expected", expected);
        rule.addProperty("replacement", replacement);
        return rule;
    }

    private static void writeRules(Path file, com.google.gson.JsonElement... entries) throws Exception {
        com.google.gson.JsonArray rules = new com.google.gson.JsonArray();
        for (com.google.gson.JsonElement entry : entries) {
            rules.add(entry);
        }
        com.google.gson.JsonObject root = new com.google.gson.JsonObject();
        root.add("rules", rules);
        Files.write(file, root.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static long fallbackTimestamp() throws Exception {
        Map<String, String> fallback = StringTranslateHelper.getFallbackLanguageMap(LOGGER);
        for (Field translatorField : StatCollector.class.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isStatic(translatorField.getModifiers())
                    || !translatorField.getType().getSimpleName().equals("StringTranslate")) {
                continue;
            }
            translatorField.setAccessible(true);
            Object translator = translatorField.get(null);
            boolean isFallback = false;
            Field timestamp = null;
            for (Field field : translator.getClass().getDeclaredFields()) {
                field.setAccessible(true);
                if (Map.class.isAssignableFrom(field.getType()) && field.get(translator) == fallback) {
                    isFallback = true;
                }
                if (field.getType() == long.class && !java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    timestamp = field;
                }
            }
            if (isFallback && timestamp != null) {
                return timestamp.getLong(translator);
            }
        }
        throw new AssertionError("fallback timestamp not found");
    }
    private static void uplinkBoundarySamples() throws Exception {
        String[] uplinkKeys = {
                "gt.blockmachines.hatch.mmuplink.me.name",
                "gt.blockmachines.hatch.mmuplink.me.tooltip",
                "gt.blockmachines.multimachine.mmuplink.name",
                "gt.blockmachines.multimachine.mmuplink.tooltip",
                "gt.blockmachines.multimachine.mmuplink.tooltip_secondary",
                "gt.blockmachines.hatch.vendinguplink.me.name",
                "gt.blockmachines.hatch.vendinguplink.me.tooltip"
        };
        String[] trackedKeys = {
                "gt.blockmachines.hatch.mmuplink.me.name",
                "gt.blockmachines.hatch.mmuplink.me.tooltip",
                "gt.blockmachines.multimachine.mmuplink.name",
                "gt.blockmachines.multimachine.mmuplink.tooltip",
                "gt.blockmachines.multimachine.mmuplink.tooltip_secondary",
                "gt.blockmachines.hatch.vendinguplink.me.name",
                "gt.blockmachines.hatch.vendinguplink.me.tooltip",
                "hatch.vendinguplink.me.name",
                "GT5U.infodata.wormhole_generator.transferred"
        };
        String clientGregTechZh = "# Configuration file\n\nlanguagefile {\n"
                + "    S:gt.blockmachines.hatch.mmuplink.me.name=量子上行链路ME连接仓\n"
                + "    S:gt.blockmachines.hatch.mmuplink.me.tooltip=量子上行链路ME连接仓。\\n使用剪线钳右键点击可更改ME连接行为。\n"
                + "    S:gt.blockmachines.multimachine.mmuplink.name=物质操纵者量子上行链路\n"
                + "    S:gt.blockmachines.multimachine.mmuplink.tooltip=机器类型：§e物质操纵者量子上行链路§r\n"
                + "    S:gt.blockmachines.multimachine.mmuplink.tooltip_secondary=§f尺寸：§69§7x§69§7x§69§7\n"
                + "    S:gt.blockmachines.hatch.vendinguplink.me.name=ME自动售货机上行链路仓\n"
                + "    S:gt.blockmachines.hatch.vendinguplink.me.tooltip=自动售货机上行仓室。\\n直接从ME网络获取输入。\n"
                + "}\n";

        Path root = Files.createTempDirectory("localization-uplink-");
        try {
            // Build mock mod jars matching 2.9.3 server ZIP: matter-manipulator (en_US only), vendingmachine (en_US + zh_CN)
            Path mmJar = root.resolve("matter-manipulator-0.1.79-GTNH.jar");
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(mmJar))) {
                zip.putNextEntry(new ZipEntry("assets/matter-manipulator/lang/en_US.lang"));
                zip.write(("gt.blockmachines.hatch.mmuplink.me.name=Quantum Uplink ME Connector Hatch\n"
                        + "gt.blockmachines.multimachine.mmuplink.name=Matter Manipulator Quantum Uplink\n")
                        .getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            Path vmJar = root.resolve("vendingmachine-0.4.107.jar");
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(vmJar))) {
                zip.putNextEntry(new ZipEntry("assets/vendingmachine/lang/en_US.lang"));
                zip.write("hatch.vendinguplink.me.name=ME Vending Uplink Hatch\n".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("assets/vendingmachine/lang/zh_CN.lang"));
                zip.write("hatch.vendinguplink.me.name=ME自动售货接入接口\n".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }

            OtherModChanger otherMod = new OtherModChanger();
            TxLoaderChanger txLoader = new TxLoaderChanger();
            GTNHLocalization gtnhLoc = new GTNHLocalization();

            // Sample 1: Pure dedicated server (official 2.9.3 server ZIP has no GregTech_zh_CN.lang and no txloader)
            clearTranslationKeys(trackedKeys);
            Path pureServerDir = Files.createDirectories(root.resolve("sample-pure-server"));
            check(!otherMod.loadLanguageFromSource(mmJar.toFile(), "matter-manipulator", "zh_CN", LOGGER),
                    "matter-manipulator jar has no zh_CN.lang");
            check(otherMod.loadLanguageFromSource(vmJar.toFile(), "vendingmachine", "zh_CN", LOGGER),
                    "vendingmachine jar provides zh_CN.lang");
            txLoader.load(LOGGER, "zh_CN", pureServerDir.resolve("config").toFile());
            gtnhLoc.load(LOGGER, "zh_CN", pureServerDir.toFile(), pureServerDir.resolve("config").toFile());
            LanguageFormatCorrections.apply("zh_CN", pureServerDir.resolve("config/serverlocalization/overrides"), LOGGER);
            equal("ME自动售货接入接口", StatCollector.translateToLocal("hatch.vendinguplink.me.name"));
            for (String key : uplinkKeys) {
                equal(key, StatCollector.translateToLocal(key));
            }

            // Sample 2: Server with copied client GregTech_zh_CN.lang (no txloader)
            clearTranslationKeys(trackedKeys);
            Path legacyFileDir = Files.createDirectories(root.resolve("sample-with-legacy-gt-lang"));
            Files.write(legacyFileDir.resolve("GregTech_zh_CN.lang"), clientGregTechZh.getBytes(StandardCharsets.UTF_8));
            otherMod.loadLanguageFromSource(mmJar.toFile(), "matter-manipulator", "zh_CN", LOGGER);
            otherMod.loadLanguageFromSource(vmJar.toFile(), "vendingmachine", "zh_CN", LOGGER);
            txLoader.load(LOGGER, "zh_CN", legacyFileDir.resolve("config").toFile());
            gtnhLoc.load(LOGGER, "zh_CN", legacyFileDir.toFile(), legacyFileDir.resolve("config").toFile());
            LanguageFormatCorrections.apply("zh_CN", legacyFileDir.resolve("config/serverlocalization/overrides"), LOGGER);
            equal("ME自动售货接入接口", StatCollector.translateToLocal("hatch.vendinguplink.me.name"));
            equal("量子上行链路ME连接仓", StatCollector.translateToLocal("gt.blockmachines.hatch.mmuplink.me.name"));
            equal("物质操纵者量子上行链路", StatCollector.translateToLocal("gt.blockmachines.multimachine.mmuplink.name"));
            equal("ME自动售货机上行链路仓", StatCollector.translateToLocal("gt.blockmachines.hatch.vendinguplink.me.name"));
            equal("自动售货机上行仓室。\\n直接从ME网络获取输入。", StatCollector.translateToLocal("gt.blockmachines.hatch.vendinguplink.me.tooltip"));
            for (String key : uplinkKeys) {
                check(!key.equals(StatCollector.translateToLocal(key)), "legacy GregTech_zh_CN.lang must populate " + key);
            }

            // Sample 3: Server with TxLoader resources + client GregTech_zh_CN.lang (production loader order preserved)
            clearTranslationKeys(trackedKeys);
            Path fullTxDir = Files.createDirectories(root.resolve("sample-with-txloader"));
            Files.write(fullTxDir.resolve("GregTech_zh_CN.lang"), clientGregTechZh.getBytes(StandardCharsets.UTF_8));
            Path txVm = Files.createDirectories(fullTxDir.resolve("config/txloader/load/Vending Machine[vendingmachine]/lang"));
            Files.write(txVm.resolve("zh_CN.lang"), "hatch.vendinguplink.me.name=ME自动售货机上行链路仓\n".getBytes(StandardCharsets.UTF_8));
            Path txGt = Files.createDirectories(fullTxDir.resolve("config/txloader/load/GregTech[gregtech]/lang"));
            Files.write(txGt.resolve("zh_CN.lang"),
                    "GT5U.infodata.wormhole_generator.transferred=%s仓（%sA %s）在最近%s秒内传输了§b%s§fEU（相当于%sA），效率为%s%%\n"
                            .getBytes(StandardCharsets.UTF_8));
            otherMod.loadLanguageFromSource(mmJar.toFile(), "matter-manipulator", "zh_CN", LOGGER);
            otherMod.loadLanguageFromSource(vmJar.toFile(), "vendingmachine", "zh_CN", LOGGER);
            txLoader.load(LOGGER, "zh_CN", fullTxDir.resolve("config").toFile());
            gtnhLoc.load(LOGGER, "zh_CN", fullTxDir.toFile(), fullTxDir.resolve("config").toFile());
            LanguageFormatCorrections.apply("zh_CN", fullTxDir.resolve("config/serverlocalization/overrides"), LOGGER);
            // TxLoader overrides VendingMachine jar without being overwritten by GregTech_zh_CN.lang
            equal("ME自动售货机上行链路仓", StatCollector.translateToLocal("hatch.vendinguplink.me.name"));
            // 7 uplinks from GregTech_zh_CN.lang remain intact
            equal("量子上行链路ME连接仓", StatCollector.translateToLocal("gt.blockmachines.hatch.mmuplink.me.name"));
            equal("物质操纵者量子上行链路", StatCollector.translateToLocal("gt.blockmachines.multimachine.mmuplink.name"));
            equal("ME自动售货机上行链路仓", StatCollector.translateToLocal("gt.blockmachines.hatch.vendinguplink.me.name"));
            // TxLoader wormhole_generator rule corrected by LanguageFormatCorrections
            equal("顶部仓（16A UV）在最近5秒内传输了§b9,876,543§fEU（相当于12.5A），效率为98.765%",
                    StatCollector.translateToLocalFormatted(
                            "GT5U.infodata.wormhole_generator.transferred",
                            "顶部", "16", "UV", "9,876,543", "12.5", "98.765", "5"));
        } finally {
            removeTemporaryTree(root);
        }
    }

    private static void clearTranslationKeys(String... keys) {
        Map<String, String> mainMap = StringTranslateHelper.getLanguageMap(LOGGER);
        Map<String, String> fallbackMap = StringTranslateHelper.getFallbackLanguageMap(LOGGER);
        for (String key : keys) {
            mainMap.remove(key);
            if (fallbackMap != null) {
                fallbackMap.remove(key);
            }
        }
    }

    private static void chatComponents() {
        Map<String, String> templates = new LinkedHashMap<>();
        templates.put("qa.inner", "内:%s");
        templates.put("qa.outer", "%2$s / %1$s / %2$s %%");
        templates.put("qa.bad", "%3$s");
        StringTranslateHelper.injectTranslations(templates, LOGGER);
        IChatComponent argument = new ChatComponentText("name");
        argument.getChatStyle().setColor(EnumChatFormatting.RED).setChatClickEvent(
                new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/example"));
        ChatComponentTranslation translation = new ChatComponentTranslation("qa.outer", "first",
                new ChatComponentTranslation("qa.inner", argument));
        translation.getChatStyle().setBold(true);
        IChatComponent root = new ChatComponentText("prefix:").appendSibling(translation);
        IChatComponent resolved = ChatTranslationResolver.resolve(root);
        equal("prefix:内:name / first / 内:name %", resolved.getUnformattedText());
        check(resolved != root && root.getSiblings().get(0) == translation, "input tree preserved");
        check(((IChatComponent) root.getSiblings().get(0)) instanceof ChatComponentTranslation, "original translation preserved");
        int styled = 0;
        for (Object item : resolved) {
            IChatComponent part = (IChatComponent) item;
            if (part.getUnformattedTextForChat().equals("name")) {
                equal(EnumChatFormatting.RED, part.getChatStyle().getColor());
                equal("/example", part.getChatStyle().getChatClickEvent().getValue());
                check(part.getChatStyle().getBold(), "inherited bold");
                styled++;
            }
        }
        equal(2, styled);
        ChatComponentTranslation bad = new ChatComponentTranslation("qa.bad", "one");
        check(ChatTranslationResolver.resolve(bad) == bad, "format failure preserves component");
        ChatComponentTranslation unknown = new ChatComponentTranslation("qa.unknown", "one");
        check(ChatTranslationResolver.resolve(unknown) instanceof ChatComponentTranslation, "unknown key stays translatable");

        ChatComponentTranslation mixed = new ChatComponentTranslation("qa.unknown",
                new ChatComponentTranslation("qa.inner", "arg"));
        mixed.getChatStyle().setBold(true);
        ChatComponentTranslation suffix = new ChatComponentTranslation("qa.inner", "tail");
        suffix.getChatStyle().setColor(EnumChatFormatting.RED)
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/example"))
                .setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ChatComponentText("hint")));
        mixed.appendSibling(suffix).appendText("!");
        String original = IChatComponent.Serializer.func_150696_a(mixed);
        IChatComponent output = ChatTranslationResolver.resolve(mixed);
        equal(original, IChatComponent.Serializer.func_150696_a(mixed));
        ChatComponentTranslation sent = (ChatComponentTranslation) IChatComponent.Serializer.func_150699_a(
                IChatComponent.Serializer.func_150696_a(output));
        equal("qa.unknown", sent.getKey());
        check(sent.getFormatArgs()[0] instanceof ChatComponentText, "known argument resolved under unknown key");
        equal("内:arg", ((IChatComponent) sent.getFormatArgs()[0]).getUnformattedText());
        equal(2, sent.getSiblings().size());
        IChatComponent tail = (IChatComponent) sent.getSiblings().get(0);
        check(tail instanceof ChatComponentText, "known sibling resolved before sending");
        equal("内:tail", tail.getUnformattedText());
        equal("!", ((IChatComponent) sent.getSiblings().get(1)).getUnformattedText());
        check(tail.getChatStyle().getBold(), "known sibling inherits unknown root style");
        equal(EnumChatFormatting.RED, tail.getChatStyle().getColor());
        equal("/example", tail.getChatStyle().getChatClickEvent().getValue());
        equal("hint", tail.getChatStyle().getChatHoverEvent().getValue().getUnformattedText());

        // Malformed templates must not roll back readable siblings, regardless of order.
        for (int broken = 0; broken < 3; broken++) {
            IChatComponent row = new ChatComponentText("");
            for (int i = 0; i < 3; i++) {
                row.appendSibling(new ChatComponentTranslation(i == broken ? "qa.bad" : "qa.inner", i));
            }
            String before = IChatComponent.Serializer.func_150696_a(row);
            IChatComponent packet = IChatComponent.Serializer.func_150699_a(
                    IChatComponent.Serializer.func_150696_a(ChatTranslationResolver.resolve(row)));
            equal(before, IChatComponent.Serializer.func_150696_a(row));
            for (int i = 0; i < 3; i++) {
                IChatComponent part = (IChatComponent) packet.getSiblings().get(i);
                if (i == broken) {
                    equal("qa.bad", ((ChatComponentTranslation) part).getKey());
                } else {
                    check(part instanceof ChatComponentText, "valid sibling resolved");
                    equal("内:" + i, part.getUnformattedText());
                }
            }
        }

        // GTNH welcome links can be plain text, or arguments in a translated sentence.
        IChatComponent link = new ChatComponentText("wiki");
        IChatComponent hint = new ChatComponentTranslation("qa.inner", "提示");
        hint.getChatStyle().setColor(EnumChatFormatting.YELLOW);
        link.getChatStyle().setChatClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, "https://example.com"))
                .setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hint));
        link.appendText("!");
        for (IChatComponent message : Arrays.asList(link, new ChatComponentTranslation("qa.inner", link))) {
            String before = IChatComponent.Serializer.func_150696_a(message);
            String wire = IChatComponent.Serializer.func_150696_a(ChatTranslationResolver.resolve(message));
            equal(before, IChatComponent.Serializer.func_150696_a(message));
            equal(wire.indexOf("hoverEvent"), wire.lastIndexOf("hoverEvent"));
            IChatComponent packet = IChatComponent.Serializer.func_150699_a(wire);
            IChatComponent text = message == link ? packet : (IChatComponent) packet.getSiblings().get(1);
            equal("https://example.com", text.getChatStyle().getChatClickEvent().getValue());
            IChatComponent hover = text.getChatStyle().getChatHoverEvent().getValue();
            check(hover instanceof ChatComponentText, "hover text resolved");
            equal("内:提示", hover.getUnformattedText());
            equal(EnumChatFormatting.YELLOW, hover.getChatStyle().getColor());
            equal("内:提示", ((IChatComponent) text.getSiblings().get(0)).getChatStyle()
                    .getChatHoverEvent().getValue().getUnformattedText());
        }
        for (HoverEvent.Action action : Arrays.asList(HoverEvent.Action.SHOW_ITEM, HoverEvent.Action.SHOW_ACHIEVEMENT)) {
            IChatComponent payload = new ChatComponentTranslation("qa.inner", "data");
            payload.getChatStyle().setChatHoverEvent(new HoverEvent(action, hint));
            HoverEvent event = ChatTranslationResolver.resolve(payload).getChatStyle().getChatHoverEvent();
            equal(action, event.getAction());
            check(event.getValue() == hint, "non-text payload preserved");
        }

        // FML adds en_US entries to the main table even on a non-English server.
        String previous = ServerLocalizationConfig.lang;
        StringTranslateHelper.getLanguageMap(LOGGER).put("qa.englishOnly", "English only");
        try {
            ChatComponentTranslation english = new ChatComponentTranslation("qa.englishOnly");
            ServerLocalizationConfig.lang = "zh_CN";
            check(ChatTranslationResolver.resolve(english) instanceof ChatComponentTranslation,
                    "FML English fallback must not override a client's own translation");
            ServerLocalizationConfig.lang = "en_US";
            IChatComponent explicit = ChatTranslationResolver.resolve(english);
            check(explicit instanceof ChatComponentText, "explicit English server uses FML English");
            equal("English only", explicit.getUnformattedText());
        } finally {
            ServerLocalizationConfig.lang = previous;
            clearTranslationKeys("qa.englishOnly");
        }
    }

    private static void downloadCache() throws Exception {
        Path root = Files.createTempDirectory("localization-download-");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", exchange -> {
            byte[] bytes = "key=中文".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (java.io.OutputStream output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.createContext("/failure", exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            equal("key=中文\n", HttpUtils.httpGet(base + "/ok"));
            Path target = root.resolve("lang.lang");
            check(HttpUtils.downloadFile(base + "/failure", target.toFile()) == null, "failed download");
            check(!Files.exists(target), "failure leaves no cache");
            check(HttpUtils.downloadFile(base + "/ok", target.toFile()) != null, "successful download");
            equal("key=中文", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
            check(HttpUtils.downloadFile(base + "/failure", target.toFile()) == null, "failed replacement");
            equal("key=中文", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
        } finally {
            server.stop(0);
            removeTemporaryTree(root);
        }
    }

    private static void clientBoundary() {
        SIDE[0] = Side.CLIENT;
        try {
            check(StringTranslateHelper.getFallbackLanguageMap(LOGGER) == null, "physical client fallback isolated");
            StringTranslateHelper.getLanguageMap(LOGGER).put("commands.network.add.success", "为 %s 成功添加 %s LP.");
            LanguageFormatCorrections.apply("zh_CN", LOGGER);
            equal("为 %s 成功添加 %s LP.", StatCollector.translateToLocal("commands.network.add.success"));
            new ServerLocalization().postInit(null);
            equal("为 %s 成功添加 %s LP.", StatCollector.translateToLocal("commands.network.add.success"));
        } finally {
            SIDE[0] = Side.SERVER;
        }
    }

    private static void removeTemporaryTree(Path root) throws Exception {
        try (java.util.stream.Stream<Path> files = Files.walk(root)) {
            for (Path path : (Iterable<Path>) files.sorted(java.util.Comparator.reverseOrder())::iterator) {
                Files.delete(path);
            }
        }
    }

    private static void equal(Object expected, Object actual) {
        check(java.util.Objects.equals(expected, actual), "expected=" + expected + ", actual=" + actual);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
