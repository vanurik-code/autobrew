package com.autobrewer;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Random;

/**
 * Контроллер «человекоподобного» движения и плавного поворота камеры/головы.
 * Избегает мгновенных рывков камеры, плавно подходит к цели на удобную дистанцию
 * и добавляет небольшие случайные паузы.
 */
public final class HumanController {
    private static final Random RANDOM = new Random();

    private static final float MAX_YAW_STEP = 14.0f;
    private static final float MAX_PITCH_STEP = 10.0f;
    private static final float LOOK_DONE_EPSILON = 2.5f;

    private int stuckTicks = 0;
    private Vec3d lastPlayerPos = null;
    private int microPausePhase = 0;

    /**
     * Плавно поворачивает камеру игрока к указанной точке.
     *
     * @return true, если прицел уже достаточно близко к цели
     */
    public boolean lookAtSmooth(ClientPlayerEntity player, Vec3d target, boolean smooth, boolean addWalkVariation) {
        Vec3d eyePos = player.getEyePos();
        double dx = target.x - eyePos.x;
        double dy = target.y - eyePos.y;
        double dz = target.z - eyePos.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float targetPitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));
        targetPitch = MathHelper.clamp(targetPitch, -88.0f, 88.0f);

        if (!smooth) {
            player.setYaw(targetYaw);
            player.setPitch(targetPitch);
            return true;
        }

        // Небольшая естественная вариация высоты взгляда при ходьбе
        if (addWalkVariation) {
            microPausePhase++;
            targetPitch = MathHelper.clamp(targetPitch + (float) Math.sin(microPausePhase * 0.22) * 1.4f, -88.0f, 88.0f);
        }

        float currentYaw = player.getYaw();
        float currentPitch = player.getPitch();

        float yawDiff = MathHelper.wrapDegrees(targetYaw - currentYaw);
        float pitchDiff = targetPitch - currentPitch;

        float distAngle = (float) Math.hypot(yawDiff, pitchDiff);
        if (distAngle <= LOOK_DONE_EPSILON) {
            // Лёгкий микро-джиттер, чтобы поворот не выглядел математически мёртвым
            float jitterYaw = (RANDOM.nextFloat() - 0.5f) * 0.25f;
            float jitterPitch = (RANDOM.nextFloat() - 0.5f) * 0.2f;
            player.setYaw(currentYaw + yawDiff * 0.65f + jitterYaw);
            player.setPitch(MathHelper.clamp(currentPitch + pitchDiff * 0.65f + jitterPitch, -88.0f, 88.0f));
            return true;
        }

        // Кривая замедления при приближении к цели (ease-out)
        float ease = MathHelper.clamp(distAngle / 42.0f, 0.22f, 1.0f);
        float yawSpeed = (MAX_YAW_STEP + RANDOM.nextFloat() * 3.0f) * ease;
        float pitchSpeed = (MAX_PITCH_STEP + RANDOM.nextFloat() * 2.2f) * ease;

        float yawStep = MathHelper.clamp(yawDiff * 0.42f, -yawSpeed, yawSpeed);
        float pitchStep = MathHelper.clamp(pitchDiff * 0.42f, -pitchSpeed, pitchSpeed);

        float jitterYaw = (RANDOM.nextFloat() - 0.5f) * 0.35f;
        float jitterPitch = (RANDOM.nextFloat() - 0.5f) * 0.25f;

        player.setYaw(currentYaw + yawStep + jitterYaw);
        player.setPitch(MathHelper.clamp(currentPitch + pitchStep + jitterPitch, -88.0f, 88.0f));
        return false;
    }

    /**
     * Плавно ведёт игрока к целевому блоку до достижения комфортной дистанции {@code stopDistance}.
     *
     * @return true, если игрок уже на дистанции взаимодействия и смотрит на блок
     */
    public boolean approachAndLook(MinecraftClient client, BlockPos targetPos, double stopDistance,
                                   boolean humanMovement, boolean smoothLook) {
        ClientPlayerEntity player = client.player;
        if (player == null) return false;

        Vec3d targetCenter = Vec3d.ofCenter(targetPos);
        double dist = player.getEntityPos().distanceTo(targetCenter);

        if (!humanMovement) {
            stopMovement(client);
            boolean looking = lookAtSmooth(player, targetCenter, smoothLook, false);
            return dist <= 4.8 && looking;
        }

        if (dist <= stopDistance) {
            stopMovement(client);
            return lookAtSmooth(player, targetCenter, smoothLook, false);
        }

        // Во время ходьбы смотрим чуть ближе к уровню горизонта в сторону цели
        Vec3d walkLookTarget = new Vec3d(targetCenter.x, player.getEyePos().y - 0.25, targetCenter.z);
        lookAtSmooth(player, walkLookTarget, smoothLook, true);

        // Проверяем угол к цели — идём вперёд, только когда смотрим примерно в нужную сторону
        double dx = targetCenter.x - player.getX();
        double dz = targetCenter.z - player.getZ();
        float desiredYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float yawError = Math.abs(MathHelper.wrapDegrees(desiredYaw - player.getYaw()));

        if (yawError < 48.0f) {
            client.options.forwardKey.setPressed(true);
            // Мягкий прыжок через ступеньку/блок высотой 1
            boolean shouldJump = player.horizontalCollision && player.isOnGround();
            client.options.jumpKey.setPressed(shouldJump);
        } else {
            client.options.forwardKey.setPressed(false);
            client.options.jumpKey.setPressed(false);
        }

        // Отслеживание застревания
        Vec3d curPos = player.getEntityPos();
        if (lastPlayerPos != null && curPos.squaredDistanceTo(lastPlayerPos) < 0.0004) {
            stuckTicks++;
            if (stuckTicks > 12 && player.isOnGround()) {
                client.options.jumpKey.setPressed(true);
            }
        } else {
            stuckTicks = 0;
        }
        lastPlayerPos = curPos;

        return false;
    }

    /**
     * Сбрасывает все нажатые ботом клавиши движения.
     */
    public void stopMovement(MinecraftClient client) {
        if (client != null && client.options != null) {
            client.options.forwardKey.setPressed(false);
            client.options.jumpKey.setPressed(false);
        }
        stuckTicks = 0;
        lastPlayerPos = null;
    }

    /**
     * Возвращает слегка рандомизированную паузу в тиках вокруг {@code baseTicks}.
     */
    public static int randomPause(int baseTicks) {
        int extra = RANDOM.nextInt(4); // +0..3 тика
        return Math.max(1, baseTicks + extra);
    }

    /**
     * Возвращает случайную короткую паузу в заданном диапазоне [min, max].
     */
    public static int randomRange(int min, int max) {
        if (max <= min) return Math.max(1, min);
        return min + RANDOM.nextInt(max - min + 1);
    }
}
