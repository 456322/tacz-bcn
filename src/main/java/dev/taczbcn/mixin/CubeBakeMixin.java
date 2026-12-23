package dev.taczbcn.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** CubePlugin guards the six array stores as a unit, before any face is constructed. */
@Pseudo
@Mixin(targets = {"com.tacz.guns.client.model.bedrock.BedrockCubeBox",
        "com.tacz.guns.client.model.bedrock.BedrockCubePerFace"}, remap = false)
abstract class CubeBakeMixin {}
