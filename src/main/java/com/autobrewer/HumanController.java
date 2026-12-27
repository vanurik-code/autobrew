package com.autobrewer;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Random;

/**
 * Контроллер «человекоподобного» движения и покадрового (frame-rate independent)
 * плавного поворота камеры/головы для Minecraft 1.21.11.
 */
public final class HumanController {
    private static final Random RANDOM = new Random();
    private static final float LOOK_DONE_EPSILON = 3.0f;

    private Vec3d activeLookTarget = null;
    private boolean walkingLookVariation = false;
    private long lastFrameNanos = 0L;
    private double swayPhase = 0.0;

    private int stuckTicks = 0;
    private Vec3d lastPlayerPos = null;

    public void setLookTarget(Vec3d target, boolean walkingVariation) {
        this.activeLookTarget = target;
        this.walkingLookVariation = walkingVariation;
    }

    public void clearLookTarget() {
        this.activeLookTarget = null;
        this.walkingLookVariation = false;
        this.lastFrameNanos = 0L;
    }

    /**
     * Вызывается каждый кадр рендера для идеально плавного поворота камеры
     * (работает на 60/144/240 FPS без рывков 20 TPS).
     */
    public void onRenderFrame(MinecraftClient client, boolean smoothLook) {
        ClientPlayerEntity player = client.player;
        if (player == null || activeLookTarget == null) {
            lastFrameNanos = 0L;
            return;
        }

        long now = System.nanoTime();
        double dt = lastFrameNanos == 0L ? 0.016 : (now - lastFrameNanos) / 1_000_000_000.0;
        lastFrameNanos = now;
        dt = MathHelper.clamp(dt, 0.0005, 0.05);

        Vec3d eyePos = player.getEyePos();
        double dx = activeLookTarget.x - eyePos.x;
        double dy = activeLookTarget.y - eyePos.y;
        double dz = activeLookTarget.z - eyePos.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float targetPitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));
        targetPitch = MathHelper.clamp(targetPitch, -88.0f, 88.0f);

        if (walkingLookVariation) {
            swayPhase += dt * 4.2;
            targetPitch = MathHelper.clamp(targetPitch + (float) Math.sin(swayPhase) * 1.1f, -88.0f, 88.0f);
        }

        if (!smoothLook) {
            player.lastYaw = targetYaw;
            player.lastPitch = targetPitch;
            player.setYaw(targetYaw);
            player.setPitch(targetPitch);
            return;
        }

        float currentYaw = player.getYaw();
        float currentPitch = player.getPitch();

        float yawDiff = MathHelper.wrapDegrees(targetYaw - currentYaw);
        float pitchDiff = targetPitch - currentPitch;

        // Экспоненциальное сглаживание (не зависит от FPS)
        float alpha = (float) (1.0 - Math.exp(-9.5 * dt));
        float newYaw = currentYaw + yawDiff * alpha;
        float newPitch = MathHelper.clamp(currentPitch + pitchDiff * alpha, -88.0f, 88.0f);

        // В Yarn 1.21.11 поля называются lastYaw / lastPitch
        player.lastYaw = currentYaw;
        player.lastPitch = currentPitch;
        player.setYaw(newYaw);
        player.setPitch(newPitch);
    }

    /**
     * Проверяет, смотрит ли игрок достаточно близко к указанной точке.
     */
    public boolean isLookingAt(ClientPlayerEntity player, Vec3d target, float maxAngleError) {
        Vec3d eyePos = player.getEyePos();
        double dx = target.x - eyePos.x;
        double dy = target.y - eyePos.y;
        double dz = target.z - eyePos.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float targetPitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));
        targetPitch = MathHelper.clamp(targetPitch, -88.0f, 88.0f);

        float yawErr = Math.abs(MathHelper.wrapDegrees(targetYaw - player.getYaw()));
        float pitchErr = Math.abs(targetPitch - player.getPitch());
        return Math.hypot(yawErr, pitchErr) <= maxAngleError;
    }

    /**
     * Плавно ведёт игрока к целевой точке {@code targetPoint} до достижения комфортной
     * ГОРИЗОНТАЛЬНОЙ дистанции {@code stopDistance}.
     *
     * @return true, если игрок уже на дистанции взаимодействия и наведён на цель
     */
    public boolean approachAndLook(MinecraftClient client, Vec3d targetPoint, double stopDistance,
                                   boolean humanMovement, boolean smoothLook) {
        ClientPlayerEntity player = client.player;
        if (player == null) return false;

        double dx = targetPoint.x - player.getX();
        double dz = targetPoint.z - player.getZ();
        double horizDist = Math.hypot(dx, dz);

        // Задаём цель покадрового сглаживания камеры
        if (horizDist > stopDistance) {
            Vec3d walkLook = new Vec3d(targetPoint.x, targetPoint.y, targetPoint.z);
            setLookTarget(walkLook, true);
        } else {
            setLookTarget(targetPoint, false);
        }

        if (!humanMovement) {
            releaseMovementKeys(client);
            boolean looked = isLookingAt(player, targetPoint, LOOK_DONE_EPSILON + 3.0f);
            return horizDist <= 4.5 && (looked || !smoothLook);
        }

        if (horizDist <= stopDistance) {
            releaseMovementKeys(client);
            return isLookingAt(player, targetPoint, LOOK_DONE_EPSILON + 2.5f);
        }

        // Угол по горизонтали до цели — идём вперёд уверенно в широком конусе
        float desiredYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float yawError = Math.abs(MathHelper.wrapDegrees(desiredYaw - player.getYaw()));

        client.options.sprintKey.setPressed(false);
        if (yawError < 75.0f) {
            client.options.forwardKey.setPressed(true);
            boolean shouldJump = player.horizontalCollision && player.isOnGround();
            client.options.jumpKey.setPressed(shouldJump);
        } else {
            client.options.forwardKey.setPressed(false);
            client.options.jumpKey.setPressed(false);
        }

        // Защита от застревания
        Vec3d curPos = player.getEntityPos();
        if (lastPlayerPos != null && curPos.squaredDistanceTo(lastPlayerPos) < 0.0002) {
            stuckTicks++;
            if (stuckTicks > 10 && player.isOnGround()) {
                client.options.jumpKey.setPressed(true);
            }
        } else {
            stuckTicks = 0;
        }
        lastPlayerPos = curPos;

        return false;
    }

    public boolean approachAndLookBlock(MinecraftClient client, BlockPos targetPos, double stopDistance,
                                        boolean humanMovement, boolean smoothLook) {
        return approachAndLook(client, Vec3d.ofCenter(targetPos), stopDistance, humanMovement, smoothLook);
    }

    /**
     * Сбрасывает нажатые клавиши движения и очищает цель поворота камеры.
     */
    public void stopMovement(MinecraftClient client) {
        releaseMovementKeys(client);
        clearLookTarget();
    }

    private void releaseMovementKeys(MinecraftClient client) {
        if (client != null && client.options != null) {
            client.options.forwardKey.setPressed(false);
            client.options.sprintKey.setPressed(false);
            client.options.jumpKey.setPressed(false);
        }
        stuckTicks = 0;
        lastPlayerPos = null;
    }

    public static int randomPause(int baseTicks) {
        return Math.max(1, baseTicks + RANDOM.nextInt(3));
    }

    public static int randomRange(int min, int max) {
        if (max <= min) return Math.max(1, min);
        return min + RANDOM.nextInt(max - min + 1);
    }
}
