package io.github.mnaputra.craftron;

import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CraftronConstants {
    public static final String MOD_ID = "craftron";
    public static final String MOD_NAME = "Craftron";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_NAME);

    private CraftronConstants() {}

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
