package com.fundamentum.quest.client;

import com.fundamentum.quest.QuestNpcs;
import com.fundamentum.client.ClientEntries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = "fundamentum", value = Dist.CLIENT)
public final class QuestNpcClient {
    private QuestNpcClient() { }

    @SubscribeEvent
    public static void renderers(RegisterEvent event) {
        if (!ClientEntries.entities(event)) return;
        ClientEntries.renderer(event, QuestNpcs.QUEST_GIVER.get(), QuestNpcRenderer::new);
    }
}
