package com.isaac.lances;

import org.bukkit.configuration.file.FileConfiguration;

/** Lances settings from config.yml (same names and defaults as the Fabric mod's lances.json). */
final class Settings {
    int targetingRange = 256;
    int singleDelayTicks = 20;
    int barrageDelayTicks = 20;
    int barrageBuildStepTicks = 6;
    double singleRadius = 6;
    double singleDamage = 48;
    int singleCraterDepth = 64;
    double singleCraterTopRadius = 6;
    double singleCraterBottomRadius = 2;
    int craterLayersPerTick = 4;
    double barrageRadius = 64;
    double barrageHalfHeight = 48;
    double barrageDamage = 16;
    int barragePulses = 7;
    int pulseIntervalTicks = 20;
    int scatteredBolts = 160;
    int boltsPerTick = 2;
    float barrageExplosionPower = 4.5f;
    boolean destroyBlocks = true;
    int cooldownTicks = 20;
    int maxActiveStrikes = 4;

    static Settings from(FileConfiguration f) {
        Settings s = new Settings();
        s.targetingRange = f.getInt("targetingRange", s.targetingRange);
        s.singleDelayTicks = f.getInt("singleDelayTicks", s.singleDelayTicks);
        s.barrageDelayTicks = f.getInt("barrageDelayTicks", s.barrageDelayTicks);
        s.barrageBuildStepTicks = f.getInt("barrageBuildStepTicks", s.barrageBuildStepTicks);
        s.singleRadius = f.getDouble("singleRadius", s.singleRadius);
        s.singleDamage = f.getDouble("singleDamage", s.singleDamage);
        s.singleCraterDepth = f.getInt("singleCraterDepth", s.singleCraterDepth);
        s.singleCraterTopRadius = f.getDouble("singleCraterTopRadius", s.singleCraterTopRadius);
        s.singleCraterBottomRadius = f.getDouble("singleCraterBottomRadius", s.singleCraterBottomRadius);
        s.craterLayersPerTick = f.getInt("craterLayersPerTick", s.craterLayersPerTick);
        s.barrageRadius = f.getDouble("barrageRadius", s.barrageRadius);
        s.barrageHalfHeight = f.getDouble("barrageHalfHeight", s.barrageHalfHeight);
        s.barrageDamage = f.getDouble("barrageDamage", s.barrageDamage);
        s.barragePulses = f.getInt("barragePulses", s.barragePulses);
        s.pulseIntervalTicks = f.getInt("pulseIntervalTicks", s.pulseIntervalTicks);
        s.scatteredBolts = f.getInt("scatteredBolts", s.scatteredBolts);
        s.boltsPerTick = f.getInt("boltsPerTick", s.boltsPerTick);
        s.barrageExplosionPower = (float) f.getDouble("barrageExplosionPower", s.barrageExplosionPower);
        s.destroyBlocks = f.getBoolean("destroyBlocks", s.destroyBlocks);
        s.cooldownTicks = f.getInt("cooldownTicks", s.cooldownTicks);
        s.maxActiveStrikes = f.getInt("maxActiveStrikes", s.maxActiveStrikes);
        return s;
    }

    void validate() {
        check("targetingRange", targetingRange, 8, 512);
        check("singleDelayTicks", singleDelayTicks, 0, 200);
        check("barrageDelayTicks", barrageDelayTicks, 0, 200);
        check("barrageBuildStepTicks", barrageBuildStepTicks, 1, 40);
        check("singleRadius", singleRadius, 1, 32);
        check("singleDamage", singleDamage, 0, 1000);
        check("singleCraterDepth", singleCraterDepth, 0, 384);
        check("singleCraterTopRadius", singleCraterTopRadius, 0.5, 16);
        check("singleCraterBottomRadius", singleCraterBottomRadius, 0.5, 16);
        check("craterLayersPerTick", craterLayersPerTick, 1, 32);
        check("barrageRadius", barrageRadius, 4, 128);
        check("barrageHalfHeight", barrageHalfHeight, 2, 192);
        check("barrageDamage", barrageDamage, 0, 1000);
        check("barragePulses", barragePulses, 1, 60);
        check("pulseIntervalTicks", pulseIntervalTicks, 1, 200);
        check("scatteredBolts", scatteredBolts, 0, 2000);
        check("boltsPerTick", boltsPerTick, 1, 32);
        check("barrageExplosionPower", barrageExplosionPower, 0, 12);
        check("cooldownTicks", cooldownTicks, 0, 72000);
        check("maxActiveStrikes", maxActiveStrikes, 1, 64);
    }

    private static void check(String name, double v, double min, double max) {
        if (Double.isNaN(v) || v < min || v > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max + " (got " + v + ")");
        }
    }
}
