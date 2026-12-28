package io.github.mnaputra.craftron.block;

import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.registry.CraftronRegistry;
import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.SpatialAudioCalculator;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;

/**
 * BlockEntity backing each LED Panel block.
 * In a multiblock Videotron, one panel is elected as the Controller (bottom-left in screen space)
 * and holds the authoritative URL, resolution, brightness, LED dot-matrix style, audio volume,
 * power state, and dimensions; member panels reference it.
 */
public class LedPanelBlockEntity extends BlockEntity {
    private static final String KEY_CONTROLLER_X = "ControllerX";
    private static final String KEY_CONTROLLER_Y = "ControllerY";
    private static final String KEY_CONTROLLER_Z = "ControllerZ";
    private static final String KEY_IS_CONTROLLER = "IsController";
    private static final String KEY_WIDTH = "ScreenWidth";
    private static final String KEY_HEIGHT = "ScreenHeight";
    private static final String KEY_URL = "Url";
    private static final String KEY_RESOLUTION = "Resolution";
    private static final String KEY_BRIGHTNESS = "Brightness";
    private static final String KEY_PIXEL_STYLE = "PixelStyle";
    private static final String KEY_POWERED = "Powered";
    private static final String KEY_VOLUME = "Volume";
    private static final String KEY_MUTED = "Muted";
    private static final String KEY_RELOAD_NONCE = "ReloadNonce";

    private BlockPos controllerPos;
    private boolean isController = true;
    private int screenWidth = 1;
    private int screenHeight = 1;
    private String url = UrlSanitizer.DEFAULT_URL;
    private VideotronResolution resolution = VideotronResolution.HD_1280x720;
    private VideotronBrightness brightness = VideotronBrightness.VIVID;
    private LedPixelStyle pixelStyle = LedPixelStyle.SUBTLE;
    private boolean powered = true;
    private int volumePercent = SpatialAudioCalculator.MAX_VOLUME_PERCENT;
    private boolean muted = false;
    private int reloadNonce = 0;

    public LedPanelBlockEntity(BlockPos pos, BlockState state) {
        super(CraftronRegistry.ledPanelBlockEntityType(), pos, state);
        this.controllerPos = pos;
    }

    public BlockPos getControllerPos() {
        return controllerPos != null ? controllerPos : worldPosition;
    }

    public boolean isController() {
        return isController;
    }

    public int getScreenWidth() {
        return screenWidth;
    }

    public int getScreenHeight() {
        return screenHeight;
    }

    public String getUrl() {
        return url;
    }

    public VideotronResolution getResolution() {
        return resolution;
    }

    public VideotronBrightness getBrightness() {
        return brightness;
    }

    public LedPixelStyle getPixelStyle() {
        return pixelStyle;
    }

    public boolean isPowered() {
        return powered;
    }

    public int getVolumePercent() {
        return volumePercent;
    }

    public boolean isMuted() {
        return muted;
    }

    public int getReloadNonce() {
        return reloadNonce;
    }

    public Direction getFacing() {
        BlockState state = getBlockState();
        if (state.hasProperty(LedPanelBlock.FACING)) {
            return state.getValue(LedPanelBlock.FACING);
        }
        return Direction.NORTH;
    }

    /**
     * Computes the exact world-space bounding box spanning all panels of this multiblock Videotron,
     * used for accurate frustum culling on NeoForge and distance checks on Fabric.
     */
    public AABB computeWorldBounds() {
        FaceBasis basis = LedPanelMultiblockManager.toFaceBasis(getFacing());
        int w = Math.max(1, screenWidth);
        int h = Math.max(1, screenHeight);

        int x0 = worldPosition.getX();
        int y0 = worldPosition.getY();
        int z0 = worldPosition.getZ();

        int x1 = x0 + basis.rx * (w - 1) + basis.ux * (h - 1);
        int y1 = y0 + basis.ry * (w - 1) + basis.uy * (h - 1);
        int z1 = z0 + basis.rz * (w - 1) + basis.uz * (h - 1);

        double minX = Math.min(x0, x1) - 0.5;
        double minY = Math.min(y0, y1) - 0.5;
        double minZ = Math.min(z0, z1) - 0.5;
        double maxX = Math.max(x0, x1) + 1.5;
        double maxY = Math.max(y0, y1) + 1.5;
        double maxZ = Math.max(z0, z1) + 1.5;
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    public LedPanelBlockEntity resolveController() {
        if (isController) {
            return this;
        }
        if (level != null && controllerPos != null && !controllerPos.equals(worldPosition)) {
            BlockEntity be = level.getBlockEntity(controllerPos);
            if (be instanceof LedPanelBlockEntity other && other.isController()) {
                return other;
            }
        }
        return this;
    }

    public void setMultiblockStructure(
            BlockPos newControllerPos,
            boolean controllerFlag,
            int width,
            int height,
            String inheritedUrl,
            VideotronResolution inheritedRes,
            VideotronBrightness inheritedBrightness,
            LedPixelStyle inheritedPixelStyle,
            boolean inheritedPowered,
            int inheritedVolumePercent,
            boolean inheritedMuted
    ) {
        this.controllerPos = newControllerPos;
        this.isController = controllerFlag;
        this.screenWidth = Math.max(1, width);
        this.screenHeight = Math.max(1, height);
        if (controllerFlag) {
            this.url = UrlSanitizer.sanitize(inheritedUrl);
            this.resolution = inheritedRes != null ? inheritedRes : VideotronResolution.HD_1280x720;
            this.brightness = inheritedBrightness != null ? inheritedBrightness : VideotronBrightness.VIVID;
            this.pixelStyle = inheritedPixelStyle != null ? inheritedPixelStyle : LedPixelStyle.SUBTLE;
            this.powered = inheritedPowered;
            this.volumePercent = SpatialAudioCalculator.clampVolume(inheritedVolumePercent);
            this.muted = inheritedMuted;
        }
        syncToClients();
    }

    public void applyConfiguration(
            String newUrl,
            VideotronResolution newResolution,
            VideotronBrightness newBrightness,
            LedPixelStyle newPixelStyle,
            boolean newPowered,
            int newVolumePercent,
            boolean newMuted,
            boolean triggerReload
    ) {
        this.url = UrlSanitizer.sanitize(newUrl);
        this.resolution = newResolution != null ? newResolution : VideotronResolution.HD_1280x720;
        this.brightness = newBrightness != null ? newBrightness : VideotronBrightness.VIVID;
        this.pixelStyle = newPixelStyle != null ? newPixelStyle : LedPixelStyle.SUBTLE;
        this.powered = newPowered;
        this.volumePercent = SpatialAudioCalculator.clampVolume(newVolumePercent);
        this.muted = newMuted;
        if (triggerReload) {
            this.reloadNonce++;
        }
        syncToClients();
    }

    private void syncToClients() {
        setChanged();
        if (level != null && !level.isClientSide()) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_ALL);
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        BlockPos ctrl = getControllerPos();
        output.putInt(KEY_CONTROLLER_X, ctrl.getX());
        output.putInt(KEY_CONTROLLER_Y, ctrl.getY());
        output.putInt(KEY_CONTROLLER_Z, ctrl.getZ());
        output.putBoolean(KEY_IS_CONTROLLER, isController);
        output.putInt(KEY_WIDTH, screenWidth);
        output.putInt(KEY_HEIGHT, screenHeight);
        output.putString(KEY_URL, url);
        output.putInt(KEY_RESOLUTION, resolution.ordinal());
        output.putInt(KEY_BRIGHTNESS, brightness.ordinal());
        output.putInt(KEY_PIXEL_STYLE, pixelStyle.ordinal());
        output.putBoolean(KEY_POWERED, powered);
        output.putInt(KEY_VOLUME, volumePercent);
        output.putBoolean(KEY_MUTED, muted);
        output.putInt(KEY_RELOAD_NONCE, reloadNonce);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        int cx = input.getIntOr(KEY_CONTROLLER_X, worldPosition.getX());
        int cy = input.getIntOr(KEY_CONTROLLER_Y, worldPosition.getY());
        int cz = input.getIntOr(KEY_CONTROLLER_Z, worldPosition.getZ());
        this.controllerPos = new BlockPos(cx, cy, cz);
        this.isController = input.getBooleanOr(KEY_IS_CONTROLLER, true);
        this.screenWidth = Math.max(1, input.getIntOr(KEY_WIDTH, 1));
        this.screenHeight = Math.max(1, input.getIntOr(KEY_HEIGHT, 1));
        this.url = UrlSanitizer.sanitize(input.getStringOr(KEY_URL, UrlSanitizer.DEFAULT_URL));
        this.resolution = VideotronResolution.byOrdinal(input.getIntOr(KEY_RESOLUTION, VideotronResolution.HD_1280x720.ordinal()));
        this.brightness = VideotronBrightness.byOrdinal(input.getIntOr(KEY_BRIGHTNESS, VideotronBrightness.VIVID.ordinal()));
        this.pixelStyle = LedPixelStyle.byOrdinal(input.getIntOr(KEY_PIXEL_STYLE, LedPixelStyle.SUBTLE.ordinal()));
        this.powered = input.getBooleanOr(KEY_POWERED, true);
        this.volumePercent = SpatialAudioCalculator.clampVolume(
                input.getIntOr(KEY_VOLUME, SpatialAudioCalculator.MAX_VOLUME_PERCENT));
        this.muted = input.getBooleanOr(KEY_MUTED, false);
        this.reloadNonce = input.getIntOr(KEY_RELOAD_NONCE, 0);
    }

    @Override
    public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
