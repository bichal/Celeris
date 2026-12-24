package net.bichal.mods.celeris_example.ringbuffer;

import net.bichal.mods.celeris_example.CelerisExample;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Drains {@link RingBufferDemo} once per server tick, and closes it with the server. */
@SuppressWarnings("removal") // Compatibility for 1.21
@EventBusSubscriber(modid = CelerisExample.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class RingBufferDemoEvents {

    private RingBufferDemoEvents() {
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        RingBufferDemo.tickIfPresent();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        RingBufferDemo.unload();
    }
}
