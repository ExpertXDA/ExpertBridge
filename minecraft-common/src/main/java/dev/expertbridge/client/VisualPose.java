package dev.expertbridge.client;

import net.minecraft.world.phys.Vec3;

import org.joml.Quaternionf;
import org.joml.Vector3f;

record VisualPose(Vec3 position, Quaternionf rotation, Vector3f scale) {}
