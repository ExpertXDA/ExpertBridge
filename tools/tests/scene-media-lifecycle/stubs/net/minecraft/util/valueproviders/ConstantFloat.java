package net.minecraft.util.valueproviders; public record ConstantFloat(float value){public static ConstantFloat of(float v){return new ConstantFloat(v);}}
