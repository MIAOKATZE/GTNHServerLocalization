package ru.glitchless.serverlocalization;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.Logger;
import ru.glitchless.serverlocalization.config.ServerLocalizationConfig;
import ru.glitchless.serverlocalization.lang.*;

import java.util.ArrayList;
import java.util.List;

@Mod(modid = ServerLocalization.MODID,
        name = ServerLocalization.NAME,
        version = ServerLocalization.VERSION,
        dependencies = "after:IC2;before:gregtech",
        acceptableRemoteVersions = "*")
public class ServerLocalization {
    public static final String MODID = "serverlocalization";
    public static final String NAME = "Server Localization";
    /**
     * 版本号由 Gradle 构建时生成的 {@link Tags} 类提供，兼容 GTNH convention。
     */
    public static final String VERSION = Tags.VERSION;

    public static Logger logger;
    private static final List<ILangChanger> langChangerList = new ArrayList<>();

    public static void addLangChanger(ILangChanger langChanger) {
        langChangerList.add(langChanger);
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        logger = event.getModLog();
        if (!FMLCommonHandler.instance().getSide().isServer()) {
            return;
        }
        ServerLocalizationConfig.init(event.getSuggestedConfigurationFile());
        addLangChanger(new VanillaChanger());
        addLangChanger(new IC2LangChanger());
        addLangChanger(new OtherModChanger());
        addLangChanger(new TxLoaderChanger());
        addLangChanger(new GTNHLocalization());

        // GTNH 2.9.0（GT5U 5.09.54.183+）：GT 系机器在 GT preInit 末注册时急切求值机器名，
        // 且 GTLanguageManager 在 StatCollector.canTranslate 命中时不再覆盖语言表 ——
        // 使用 @Mod 的 before:gregtech 排序约束，赶在 GT preInit 之前
        // 完成注入，机器名等急切求值文本才能拿到目标语言。
        applyLanguageChangers("preInit");
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        if (!FMLCommonHandler.instance().getSide().isServer()) {
            return;
        }
        // IC2 installs its English table during postInit, before our second pass.
        applyLanguageChangers("postInit");
    }

    /**
     * 按注册顺序执行全部 lang changer。preInit 与 postInit 各调用一次：
     * preInit 抢在 GT5U 机器注册之前（急切求值路径），postInit 覆盖后续写入的英文（懒解析路径）。
     */
    private void applyLanguageChangers(String phase) {
        final String lang = ServerLocalizationConfig.lang;
        for (ILangChanger langChanger : langChangerList) {
            try {
                logger.info("[" + phase + "] Applying lang for " + langChanger.getClass().getSimpleName());
                langChanger.changeLanguage(logger, lang);
            } catch (Exception ex) {
                logger.error("[" + phase + "] Failed " + langChanger.getClass().getSimpleName(), ex);
            }
        }
        LanguageFormatCorrections.apply(lang, logger);
    }
}
