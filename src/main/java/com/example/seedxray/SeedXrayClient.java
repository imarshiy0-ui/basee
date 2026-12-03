package com.example.seedxray;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.*;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.RegistryKey;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import org.joml.Matrix4f;

import java.util.*;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class SeedXrayClient implements ClientModInitializer {
    static boolean enabled = true;
    static long seed = -8447111402800171691L;
    static final int RADIUS = 5;              // chunks
    static final boolean DEEPSLATE_DIAMOND_ONLY = true;

    static final Map<Long, List<int[]>> CACHE = new HashMap<>();
    static RegistryKey<World> lastDim;

    static final Set<RegistryKey<Biome>> MOUNTAIN = Set.of(
            BiomeKeys.WINDSWEPT_HILLS, BiomeKeys.WINDSWEPT_GRAVELLY_HILLS, BiomeKeys.WINDSWEPT_FOREST,
            BiomeKeys.MEADOW, BiomeKeys.GROVE, BiomeKeys.SNOWY_SLOPES, BiomeKeys.FROZEN_PEAKS,
            BiomeKeys.JAGGED_PEAKS, BiomeKeys.STONY_PEAKS, BiomeKeys.CHERRY_GROVE);

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
            dispatcher.register(literal("seedxray")
                .then(literal("toggle").executes(c -> {
                    enabled = !enabled;
                    msg(c.getSource(), "SeedXray " + (enabled ? "ON" : "OFF"));
                    return 1;
                }))
                .then(literal("index")
                    .then(argument("feature", StringArgumentType.word())
                        .then(argument("n", IntegerArgumentType.integer(0, 200)).executes(c -> {
                            String f = StringArgumentType.getString(c, "feature").toUpperCase(Locale.ROOT);
                            try {
                                OreSim.Kind.valueOf(f).index = IntegerArgumentType.getInteger(c, "n");
                                CACHE.clear();
                                msg(c.getSource(), f + " index = " + IntegerArgumentType.getInteger(c, "n"));
                            } catch (IllegalArgumentException e) {
                                msg(c.getSource(), "Features: " + Arrays.toString(OreSim.Kind.values()));
                            }
                            return 1;
                        }))))
                .then(argument("seed", LongArgumentType.longArg()).executes(c -> {
                    seed = LongArgumentType.getLong(c, "seed");
                    CACHE.clear();
                    enabled = true;
                    msg(c.getSource(), "Seed set to " + seed);
                    return 1;
                }))));

        WorldRenderEvents.LAST.register(SeedXrayClient::render);
    }

    static void msg(FabricClientCommandSource s, String t) { s.sendFeedback(Text.literal(t)); }

    static void render(WorldRenderContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld w = mc.world;
        if (!enabled || w == null || mc.player == null || ctx.matrixStack() == null) return;

        if (w.getRegistryKey() != lastDim) { CACHE.clear(); lastDim = w.getRegistryKey(); }
        OreSim.Dim dim;
        if (w.getRegistryKey() == World.OVERWORLD) dim = OreSim.Dim.OVERWORLD;
        else if (w.getRegistryKey() == World.NETHER) dim = OreSim.Dim.NETHER;
        else return;

        Vec3d cam = ctx.camera().getPos();
        Matrix4f m = ctx.matrixStack().peek().getPositionMatrix();
        ChunkPos pc = mc.player.getChunkPos();

        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.lineWidth(2.0f);
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        BufferBuilder b = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);

        BlockPos.Mutable mp = new BlockPos.Mutable();
        OreSim.Kind[] kinds = OreSim.Kind.values();
        for (int cx = pc.x - RADIUS; cx <= pc.x + RADIUS; cx++) {
            for (int cz = pc.z - RADIUS; cz <= pc.z + RADIUS; cz++) {
                long key = ChunkPos.toLong(cx, cz);
                List<int[]> list = CACHE.get(key);
                if (list == null) {
                    if (!w.getChunkManager().isChunkLoaded(cx, cz)) continue;
                    list = compute(w, dim, cx, cz);
                    CACHE.put(key, list);
                }
                for (int[] p : list) {
                    if (w.getBlockState(mp.set(p[0], p[1], p[2])).isAir()) continue;
                    float[] col = color(kinds[p[3]]);
                    box(b, m, (float) (p[0] - cam.x), (float) (p[1] - cam.y), (float) (p[2] - cam.z), col);
                }
            }
        }
        BufferRenderer.drawWithGlobalProgram(b.end());
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    static List<int[]> compute(ClientWorld w, OreSim.Dim dim, int cx, int cz) {
        List<int[]> res = new ArrayList<>();
        BlockPos.Mutable mp = new BlockPos.Mutable();
        for (OreSim.Kind k : OreSim.Kind.values()) {
            if (k.dim != dim) continue;
            for (int[] p : OreSim.generate(k, seed, cx, cz)) {
                int y = p[1];
                if (dim == OreSim.Dim.OVERWORLD && (y < -64 || y > 319)) continue;
                if (k.name().startsWith("DIAMOND") && DEEPSLATE_DIAMOND_ONLY && y >= 0) continue;
                if (k == OreSim.Kind.EMERALD) {
                    var key = w.getBiome(mp.set(p[0], y, p[2])).getKey();
                    if (key.isEmpty() || !MOUNTAIN.contains(key.get())) continue;
                }
                res.add(new int[]{p[0], y, p[2], k.ordinal()});
            }
        }
        return res;
    }

    static float[] color(OreSim.Kind k) {
        return switch (k) {
            case DIAMOND, DIAMOND_LARGE, DIAMOND_BURIED -> new float[]{0f, 1f, 1f, 1f};
            case EMERALD -> new float[]{0f, 1f, 0.2f, 1f};
            default -> new float[]{1f, 0.5f, 0.1f, 1f};
        };
    }

    static void box(BufferBuilder b, Matrix4f m, float x, float y, float z, float[] c) {
        for (int i = 0; i < 8; i++) {
            for (int a = 1; a <= 4; a <<= 1) {
                if ((i & a) != 0) continue;
                int j = i | a;
                b.vertex(m, x + (i & 1), y + ((i >> 1) & 1), z + ((i >> 2) & 1)).color(c[0], c[1], c[2], c[3]);
                b.vertex(m, x + (j & 1), y + ((j >> 1) & 1), z + ((j >> 2) & 1)).color(c[0], c[1], c[2], c[3]);
            }
        }
    }
}
