package com.autobrewer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Конфигурация мода AutoBrewer с сохранением в config/autobrewer.json.
 * Гарантирует, что inputPos никогда не попадает в outputPositions.
 */
public class BrewerConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("autobrewer.json");

    public Pos inputPos = null;
    public Pos waterPos = null;
    public List<Pos> standPositions = new ArrayList<>();
    public List<Pos> outputPositions = new ArrayList<>();
    public String recipeName = "strength2";
    public String modifier = "normal"; // normal | splash | lingering
    public int delayTicks = 4;
    public boolean autoFillWater = true;
    public boolean humanMovement = true;
    public boolean smoothLook = true;
    public boolean showHud = true;
    public boolean autoSellOnFull = false;
    public String ahSellPrice = "1000";
    public int ahSellDelayTicks = 25;
    public int totalBrewed = 0;

    public static BrewerConfig load() {
        if (!Files.exists(CONFIG_PATH)) {
            BrewerConfig config = new BrewerConfig();
            config.save();
            return config;
        }
        try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
            BrewerConfig loaded = GSON.fromJson(reader, BrewerConfig.class);
            if (loaded == null) {
                loaded = new BrewerConfig();
            }
            loaded.normalize();
            return loaded;
        } catch (IOException e) {
            AutoBrewerClient.LOGGER.error("Не удалось загрузить config/autobrewer.json", e);
            return new BrewerConfig();
        }
    }

    public void save() {
        normalize();
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            AutoBrewerClient.LOGGER.error("Не удалось сохранить config/autobrewer.json", e);
        }
    }

    private void normalize() {
        if (standPositions == null) standPositions = new ArrayList<>();
        if (outputPositions == null) outputPositions = new ArrayList<>();
        // Жёсткая защита: input-сундук никогда не может быть выходным сундуком
        if (inputPos != null) {
            outputPositions.removeIf(p -> p == null || p.equals(inputPos));
        }
        if (recipeName == null || recipeName.isBlank()) recipeName = "strength2";
        if (modifier == null || (!modifier.equals("normal") && !modifier.equals("splash") && !modifier.equals("lingering"))) {
            modifier = "normal";
        }
        if (delayTicks < 1) delayTicks = 1;
        if (delayTicks > 40) delayTicks = 40;
        if (ahSellPrice == null) ahSellPrice = "1000";
        ahSellPrice = sanitizePrice(ahSellPrice);
        if (ahSellDelayTicks < 10) ahSellDelayTicks = 10;
        if (ahSellDelayTicks > 200) ahSellDelayTicks = 200;
        if (totalBrewed < 0) totalBrewed = 0;
    }

    public static String sanitizePrice(String raw) {
        if (raw == null) return "";
        return raw.replace("/", "").replace(" ", "").trim();
    }

    public boolean isAhSellPriceValid() {
        String p = sanitizePrice(ahSellPrice);
        if (p.isEmpty()) return false;
        try {
            return Double.parseDouble(p) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public BlockPos getInputBlockPos() {
        return inputPos != null ? inputPos.toBlockPos() : null;
    }

    public void setInputPos(BlockPos pos) {
        this.inputPos = pos != null ? Pos.fromBlockPos(pos) : null;
        if (this.inputPos != null && this.outputPositions != null) {
            this.outputPositions.removeIf(p -> p.equals(this.inputPos));
        }
        save();
    }

    public BlockPos getWaterBlockPos() {
        return waterPos != null ? waterPos.toBlockPos() : null;
    }

    public void setWaterPos(BlockPos pos) {
        this.waterPos = pos != null ? Pos.fromBlockPos(pos) : null;
        save();
    }

    public boolean addStand(BlockPos pos) {
        Pos p = Pos.fromBlockPos(pos);
        if (standPositions.contains(p)) return false;
        standPositions.add(p);
        save();
        return true;
    }

    public void clearStands() {
        standPositions.clear();
        save();
    }

    public boolean addOutput(BlockPos pos) {
        Pos p = Pos.fromBlockPos(pos);
        if (inputPos != null && inputPos.equals(p)) return false;
        if (outputPositions.contains(p)) return false;
        outputPositions.add(p);
        save();
        return true;
    }

    public void clearOutputs() {
        outputPositions.clear();
        save();
    }

    public List<BlockPos> getStandBlockPositions() {
        List<BlockPos> result = new ArrayList<>(standPositions.size());
        for (Pos p : standPositions) result.add(p.toBlockPos());
        return result;
    }

    public List<BlockPos> getOutputBlockPositions() {
        List<BlockPos> result = new ArrayList<>(outputPositions.size());
        for (Pos p : outputPositions) {
            if (inputPos != null && inputPos.equals(p)) continue;
            result.add(p.toBlockPos());
        }
        return result;
    }

    public PotionRecipes.Modifier getModifierEnum() {
        return PotionRecipes.Modifier.fromId(modifier);
    }

    public record Pos(int x, int y, int z) {
        public static Pos fromBlockPos(BlockPos pos) {
            return new Pos(pos.getX(), pos.getY(), pos.getZ());
        }

        public BlockPos toBlockPos() {
            return new BlockPos(x, y, z);
        }

        @Override
        public String toString() {
            return "(" + x + ", " + y + ", " + z + ")";
        }
    }
}
