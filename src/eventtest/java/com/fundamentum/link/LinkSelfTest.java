package com.fundamentum.link;

import com.fundamentum.event.FEvents;
import com.fundamentum.port.FId;
import com.fundamentum.port.FLife;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The signal and readout test. It runs inside {@code gradlew runServer -Peventtest} at tick 20, before the event test
 * stops the server, and writes linktest-result.txt. Log lines start with LINKTEST.
 */
public final class LinkSelfTest {
    private LinkSelfTest() { }

    private static final Logger LOG = LoggerFactory.getLogger("Fundamentum");
    private static final List<String> LINES = new ArrayList<>();
    private static boolean failed;
    private static int ticks;

    public static void init() {
        if (System.getProperty("fundamentum.eventtest") == null) return;
        FLife.serverTick(LinkSelfTest::tick);
    }

    private static void check(boolean ok, String what) {
        String line = (ok ? "PASS " : "FAIL ") + what;
        if (!ok) failed = true;
        LINES.add(line);
        if (ok) LOG.info("LINKTEST {}", line);
        else LOG.error("LINKTEST {}", line);
    }

    private static void tick(MinecraftServer server) {
        if (++ticks != 20) return;
        try {
            run(server);
        } catch (Throwable t) {
            LOG.error("LINKTEST threw", t);
            check(false, "threw " + t);
        }
        LINES.add(failed ? "RESULT FAIL" : "RESULT PASS");
        LOG.info("LINKTEST RESULT {}", failed ? "FAIL" : "PASS");
        try {
            Files.write(Path.of("linktest-result.txt"), LINES);
        } catch (IOException e) {
            LOG.error("LINKTEST could not write the result file", e);
        }
    }

    private static FId id(String s) {
        return FId.of("linktest", s);
    }

    private static void run(MinecraftServer server) {
        BlockPos pos = new BlockPos(3, 70, -4);

        // the type is registered
        check(FEvents.type(Signal.class) != null && FEvents.idOf(Signal.class).equals(FId.of("fundamentum", "signal")), "signal is a registered event type");

        // posting and hearing, with the payload intact
        List<String> heard = new ArrayList<>();
        Signals.listen(id("ring"), s -> heard.add(s.id() + "@" + s.pos().toShortString() + " k=" + s.kind() + " s=" + s.strength() + " m=" + s.text("tuning", "-")));
        check(Signals.heard(id("ring")) && !Signals.heard(id("nobody")), "heard reports listeners");
        boolean cancelled = Signals.post(Signal.of(id("ring"), server.overworld(), pos).kind(id("bronze")).strength(4.5).with("tuning", "low"));
        check(!cancelled && heard.equals(List.of("linktest:ring@3, 70, -4 k=linktest:bronze s=4.5 m=low")), "listener got the payload: " + heard);
        check(Signals.posted().contains(id("ring")), "posted ids are tracked");

        // data helpers
        Signal s = Signal.of(id("data"), null, pos).with("n", 2.5).with("yes", true).with("t", "x");
        check(s.number("n", 0) == 2.5 && s.flag("yes") && !s.flag("no") && s.text("t", "").equals("x") && s.number("t", 9) == 9, "data helpers");
        check(Signal.of(id("data"), null, null).pos().equals(BlockPos.ZERO), "no position defaults to zero");

        // answers travel back to the poster
        Signals.listen(id("ask"), sig -> sig.answer("fraction", 0.5));
        Signal ask = Signal.of(id("ask"), server.overworld(), pos);
        Signals.post(ask);
        check(ask.number("fraction", -1) == 0.5, "a listener's answer reaches the poster");

        // cancelling only works when declared
        Signals.listen(id("stop"), (sig, call) -> call.cancel());
        check(!Signals.post(Signal.of(id("stop"), server.overworld(), pos)), "cancel is ignored when not declared");
        Signals.declare(id("stop"), true);
        List<String> after = new ArrayList<>();
        Signals.listen(id("stop"), sig -> after.add("late"));
        check(Signals.post(Signal.of(id("stop"), server.overworld(), pos)) && after.isEmpty(), "cancel works when declared and stops later listeners");

        // a throwing listener does not break the others
        List<String> ok = new ArrayList<>();
        Signals.listen(id("boom"), sig -> {
            throw new IllegalStateException("test throw");
        });
        Signals.listen(id("boom"), sig -> ok.add("ran"));
        Signals.post(Signal.of(id("boom"), server.overworld(), pos));
        check(ok.equals(List.of("ran")), "a throwing listener is skipped");

        // a signal loop is cut off
        int[] count = {0};
        Signals.listen(id("loop"), sig -> {
            count[0]++;
            Signals.post(Signal.of(id("loop"), server.overworld(), pos));
        });
        Signals.post(Signal.of(id("loop"), server.overworld(), pos));
        check(count[0] == Signals.MAX_DEPTH, "a feedback loop stops at the depth limit: " + count[0]);

        // listen to all
        List<FId> all = new ArrayList<>();
        Signals.listenAll((sig, call) -> all.add(sig.id()));
        Signals.post(Signal.of(id("x1"), null, pos));
        Signals.post(Signal.of(id("x2"), null, pos));
        check(all.equals(List.of(id("x1"), id("x2"))), "listenAll hears every id: " + all);

        // the event reaches the by-id listeners and where conditions
        List<FId> byId = new ArrayList<>();
        FEvents.listen(FId.of("fundamentum", "signal"), (e, call) -> byId.add(((Signal) e).id()));
        Signals.post(Signal.of(id("ring"), null, pos).strength(7));
        JsonObject where = new JsonObject();
        where.addProperty("id", "linktest:ring");
        check(byId.contains(id("ring")) && FEvents.matches(Signal.of(id("ring"), null, pos), where), "signals are ecosystem events and match where");

        // readouts
        FId wind = id("wind");
        check(Readouts.read(wind, Readouts.Query.at(server.overworld(), pos)).isEmpty() && Readouts.value(wind, Readouts.Query.at(null, pos), 3) == 3, "no reader gives the fallback");
        Readouts.register(wind, q -> Readouts.Reading.of(q.pos().getX()).with("direction", 90).withText("name", "west"));
        Optional<Readouts.Reading> r = Readouts.read(wind, Readouts.Query.at(server.overworld(), pos));
        check(r.isPresent() && r.get().value() == 3 && r.get().number("direction", 0) == 90 && r.get().text("name", "").equals("west"), "a reader answers with numbers and text");
        check(Readouts.has(wind) && Readouts.ids().contains(wind), "has and ids");

        // priority and null passing
        FId pick = id("pick");
        Readouts.register(pick, 0, q -> Readouts.Reading.of(1));
        Readouts.register(pick, 10, q -> q.args().containsKey("only") ? Readouts.Reading.of(2) : null);
        check(Readouts.value(pick, Readouts.Query.at(null, pos), 0) == 1, "a reader that returns null passes to the next");
        check(Readouts.value(pick, Readouts.Query.at(null, pos).with("only", "y"), 0) == 2, "the higher priority is asked first");
        check(Readouts.yes(pick, Readouts.Query.at(null, pos), false), "yes readout");

        // a throwing reader is skipped
        FId bad = id("bad");
        Readouts.register(bad, 5, q -> {
            throw new IllegalStateException("test throw");
        });
        Readouts.register(bad, 0, q -> Readouts.Reading.of(8));
        check(Readouts.value(bad, Readouts.Query.at(null, pos), 0) == 8, "a throwing reader is skipped");

        // the built-in aura readout is there and answers nothing for an empty spot
        check(Readouts.has(LinkIds.AURA), "fundamentum:aura is registered");
        check(Readouts.read(LinkIds.AURA, Readouts.Query.at(server.overworld(), new BlockPos(0, 300, 0))).isEmpty(), "aura readout is empty with nobody there");

        // the catalogue ids are namespaced to their publisher
        check(LinkIds.BELL_RUNG.namespace().equals("campanile") && LinkIds.WIND.namespace().equals("tempestas") && LinkIds.VOW_BROKEN.namespace().equals("votum"), "catalogue ids use the publisher's namespace");
    }
}
