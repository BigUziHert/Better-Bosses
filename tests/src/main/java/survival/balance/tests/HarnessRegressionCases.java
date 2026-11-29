package survival.balance.tests;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.GameRules;

final class HarnessRegressionCases {
    private HarnessRegressionCases() {}

    static void run(CommandSourceStack source, ServerLevel level, Path results) throws Exception {
        demoOwnership(level);
        fightShutdown(source,level);
        fightWriteFailure(source,level);
        evidenceFailure(results);
        var cause=new IllegalStateException("fixture suite failure");
        check("reflective_suite_failure_preserves_cause",BossBalanceTests.suiteCause(new java.lang.reflect.InvocationTargetException(new java.lang.reflect.InvocationTargetException(cause)))==cause);
        check("disconnect_is_not_death","disconnected".equals(FightLifecycle.playerOutcome(false,false,false,false)));
        check("observed_death_precedes_removal","lost".equals(FightLifecycle.playerOutcome(true,false,false,false)));
        check("observed_downing","lost_downed".equals(FightLifecycle.playerOutcome(true,true,true,true)));
        check("healthy_client_active",FightLifecycle.playerOutcome(false,false,true,true)==null);
    }

    private static void demoOwnership(ServerLevel level) {
        ArmorStand bystander=new ArmorStand(level,8,201,8);
        ArmorStand demo=new ArmorStand(level,9,201,8);
        ArmorStand oldFight=new ArmorStand(level,10,201,8);
        demo.addTag("bbshow_entity");
        oldFight.addTag("bbfight_entity");
        if (!level.addFreshEntity(bystander) || !level.addFreshEntity(demo) || !level.addFreshEntity(oldFight)) {
            bystander.discard();demo.discard();oldFight.discard();
            throw new IllegalStateException("Could not create the ownership fixtures");
        }
        String property="survival.bossBalance.testMode";
        String original=System.getProperty(property);
        try {
            System.clearProperty(property);
            boolean blocked=false;
            try { VisibleBossDemo.stop(level.getServer()); } catch (IllegalStateException expected) { blocked=true; }
            check("stop_requires_test_mode",blocked && !demo.isRemoved() && !bystander.isRemoved());
            System.setProperty(property,original);
            VisibleBossDemo.stop(level.getServer());
            check("stop_removes_only_demo",demo.isRemoved() && !bystander.isRemoved() && !oldFight.isRemoved());
            FightLifecycle.discardTagged(level,"bbfight_entity");
            check("stale_fight_ownership",oldFight.isRemoved() && !bystander.isRemoved());
        } finally {
            System.setProperty(property,original);
            bystander.discard();demo.discard();oldFight.discard();
        }
    }

    private static void fightShutdown(CommandSourceStack source,ServerLevel level) throws Exception {
        var server=level.getServer();
        var rules=level.getGameRules();
        boolean regen=rules.getBoolean(GameRules.RULE_NATURAL_REGENERATION);
        boolean grief=rules.getBoolean(GameRules.RULE_MOBGRIEFING);
        boolean spawning=rules.getBoolean(GameRules.RULE_DOMOBSPAWNING);
        var forced=new java.util.HashSet<Long>(level.getForcedChunks());
        FullFightCases.start(source,"twilightforest:naga","diamond",200);
        try {
            FullFightCases.advance(server);
            boolean blocked=false;
            try { BossBalanceTests.setup(source,"should_be_blocked"); }
            catch(IllegalStateException expected) { blocked=true; }
            check("staged_suite_cannot_change_fight_rules",blocked &&
                rules.getBoolean(GameRules.RULE_NATURAL_REGENERATION) && rules.getBoolean(GameRules.RULE_MOBGRIEFING));
            boolean secondBlocked=false;
            try { RiseFightCases.start(source,"block_factorys_bosses:yeti","diamond",200); }
            catch(IllegalStateException expected) { secondBlocked=true; }
            check("other_fight_cannot_start",secondBlocked);
            Path output=fightOutput();
            FullFightCases.stop(server);
            var last=JsonParser.parseString(Files.readString(output.resolve("summary.json"))).getAsJsonArray().get(0).getAsJsonObject();
            check("shutdown_terminal_outcome",last.get("outcome").getAsString().equals("interrupted"));
            check("shutdown_restores_rules",regen==rules.getBoolean(GameRules.RULE_NATURAL_REGENERATION) &&
                grief==rules.getBoolean(GameRules.RULE_MOBGRIEFING) && spawning==rules.getBoolean(GameRules.RULE_DOMOBSPAWNING));
            check("shutdown_restores_forced_chunks",forced.equals(new java.util.HashSet<Long>(level.getForcedChunks())));
            check("shutdown_unlocks_suites",!FullFightCases.busy() && !RiseFightCases.busy());
        } finally {
            FullFightCases.stop(server);
            if(RiseFightCases.busy())RiseFightCases.cancel(source);
        }
    }

    private static Path fightOutput() throws ReflectiveOperationException {
        var field=FullFightCases.class.getDeclaredField("output");
        field.setAccessible(true);
        return (Path)field.get(null);
    }

    private static void fightWriteFailure(CommandSourceStack source,ServerLevel level) throws Exception {
        var server=level.getServer();
        FullFightCases.start(source,"twilightforest:naga","diamond",200);
        Path output=fightOutput();
        Path blocked=output.resolve("01-twilightforest_naga-diamond.jsonl");
        try {
            // No real fight output exists yet. A directory at the expected file path
            // exercises the game's recording/error path without locking another process.
            Files.createDirectories(blocked);
            FullFightCases.advance(server);
            FullFightCases.advance(server);
            var last=JsonParser.parseString(Files.readString(output.resolve("summary.json"))).getAsJsonArray().get(0).getAsJsonObject();
            check("controller_io_failure_invalidates_fight",last.get("outcome").getAsString().equals("evidence_error"));
            check("controller_io_failure_records_file",last.get("reason").getAsString().contains(blocked.getFileName().toString()));
            check("controller_io_failure_releases_queue",!FullFightCases.busy());
        } finally {
            FullFightCases.stop(server);
            Files.deleteIfExists(blocked);
        }
    }

    private static void evidenceFailure(Path results) throws Exception {
        Files.createDirectories(results);
        Path directory=Files.createTempDirectory(results,"harness-io-");
        Path blocker=Files.createFile(directory.resolve("regular-file"));
        Path summary=directory.resolve("summary.json");
        try {
            FightEvidence evidence=new FightEvidence();
            evidence.append(blocker.resolve("fight.jsonl"),"{}");
            check("failed_callback_write_recorded",evidence.error()!=null);
            evidence.writeReport(summary,"{\"outcome\":\"evidence_error\"}");
            check("can_report_incomplete_fight_after_write_failure",JsonParser.parseString(Files.readString(summary))
                .getAsJsonObject().get("outcome").getAsString().equals("evidence_error"));
        } finally {
            Files.deleteIfExists(summary);Files.deleteIfExists(blocker);Files.deleteIfExists(directory);
        }
    }

    private static void check(String name,boolean passed) {
        BossBalanceTests.result("harness_"+name,"test_helper",1,passed?1:0);
    }
}
