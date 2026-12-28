package io.github.mnaputra.craftron.block;

import com.mojang.serialization.Codec;
import io.github.mnaputra.craftron.browser.UrlSanitizer;
import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.config.NavigationRules;
import io.github.mnaputra.craftron.network.UpdateVideotronPayload;
import io.github.mnaputra.craftron.network.VideotronServer;
import io.github.mnaputra.craftron.registry.CraftronRegistry;
import io.github.mnaputra.craftron.sync.PageAddresses;
import io.github.mnaputra.craftron.sync.SharedDisplayState;
import io.github.mnaputra.craftron.videotron.LedPixelStyle;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.RedstoneMode;
import io.github.mnaputra.craftron.videotron.SpatialAudioCalculator;
import io.github.mnaputra.craftron.videotron.VideotronBrightness;
import io.github.mnaputra.craftron.videotron.VideotronResolution;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.UUIDUtil;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * BlockEntity backing each LED Panel block.
 * In a multiblock Videotron, one panel is elected as the Controller (bottom-left in screen space)
 * and holds the authoritative page, resolution, brightness, LED dot-matrix style, audio volume,
 * power state, redstone presets, and dimensions; member panels reference it.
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
    private static final String KEY_REDSTONE_MODE = "RedstoneMode";
    private static final String KEY_REDSTONE_SIGNAL = "RedstoneSignal";
    private static final String KEY_PRESETS = "Presets";
    private static final String KEY_REVISION = "PageRevision";
    private static final String KEY_MEDIA = "Media";
    private static final String KEY_MEDIA_PLAYING = "Playing";
    private static final String KEY_MEDIA_TIME = "Time";
    private static final String KEY_MEDIA_RATE = "Rate";
    private static final String KEY_SCROLL_X = "ScrollX";
    private static final String KEY_SCROLL_Y = "ScrollY";
    /** Only sent to clients, never saved. */
    private static final String KEY_LEADER = "Leader";
    private static final String KEY_AUTHOR = "Author";

    private static final int UNKNOWN_SIGNAL = -1;
    /** A signal has to stay the same for this long, so flickering circuits do not keep loading pages. */
    private static final int REDSTONE_SETTLE_TICKS = 4;
    private static final int REDSTONE_RETRY_TICKS = 40;

    private BlockPos controllerPos;
    private boolean isController = true;
    private int screenWidth = 1;
    private int screenHeight = 1;
    private final SharedDisplayState shared = new SharedDisplayState();
    private boolean sharedStateLoaded = false;
    private VideotronResolution resolution = VideotronResolution.HD_1280x720;
    private VideotronBrightness brightness = VideotronBrightness.VIVID;
    private LedPixelStyle pixelStyle = LedPixelStyle.SUBTLE;
    private boolean powered = true;
    private int volumePercent = SpatialAudioCalculator.MAX_VOLUME_PERCENT;
    private boolean muted = false;
    private int reloadNonce = 0;
    private RedstoneMode redstoneMode = RedstoneMode.IGNORE;
    private final String[] presets = emptyPresets();
    private int redstoneSignal = UNKNOWN_SIGNAL;
    private int settlingSignal = UNKNOWN_SIGNAL;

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

    private static String[] emptyPresets() {
        String[] empty = new String[RedstoneMode.MAX_SIGNAL];
        Arrays.fill(empty, "");
        return empty;
    }

    /** Page, playback and scroll position shared by everyone looking at this screen. */
    public SharedDisplayState shared() {
        return shared;
    }

    public String getUrl() {
        return shared.url();
    }

    /**
     * Address to send to clients. A page stored before the server's rules forbade it is replaced, but not forgotten.
     */
    public String getPermittedUrl() {
        boolean permitted = CraftronServerConfig.get().navigation().check(getUrl()) == NavigationRules.Verdict.ALLOWED;
        return permitted ? getUrl() : UrlSanitizer.DEFAULT_URL;
    }

    public RedstoneMode getRedstoneMode() {
        return redstoneMode;
    }

    /**
     * @param number from 1 to {@value RedstoneMode#MAX_SIGNAL}
     * @return address of the preset, empty if it is not set
     */
    public String getPreset(int number) {
        return presets[number - 1];
    }

    /** Redstone signal the screen last reacted to, or a negative value. */
    public int getRedstoneSignal() {
        return redstoneSignal;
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

    /**
     * @param settings screen whose page and settings a controller shows, or {@code null} to keep its own
     */
    public void setMultiblockStructure(
            BlockPos newControllerPos,
            boolean controllerFlag,
            int width,
            int height,
            LedPanelBlockEntity settings
    ) {
        this.controllerPos = newControllerPos;
        this.isController = controllerFlag;
        this.screenWidth = Math.max(1, width);
        this.screenHeight = Math.max(1, height);
        if (controllerFlag) {
            if (settings != null && settings != this) {
                copySettings(settings);
            }
            requestRedstoneUpdate();
        }
        syncToClients();
    }

    private void copySettings(LedPanelBlockEntity other) {
        this.resolution = other.resolution;
        this.brightness = other.brightness;
        this.pixelStyle = other.pixelStyle;
        this.powered = other.powered;
        this.volumePercent = other.volumePercent;
        this.muted = other.muted;
        this.redstoneMode = other.redstoneMode;
        this.redstoneSignal = other.redstoneSignal;
        System.arraycopy(other.presets, 0, presets, 0, presets.length);
        shared.copyPageFrom(other.shared, VideotronServer.now());
    }

    /**
     * When the controller panel is broken, hands page and settings to another panel of the screen.
     */
    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        super.preRemoveSideEffects(pos, state);
        if (level == null || !isController) {
            return;
        }
        for (BlockPos memberPos : memberPositions()) {
            if (!memberPos.equals(worldPosition) && level.isLoaded(memberPos)
                    && level.getBlockEntity(memberPos) instanceof LedPanelBlockEntity heir) {
                heir.copySettings(this);
                heir.setMultiblockStructure(memberPos, true, screenWidth, screenHeight, null);
                return;
            }
        }
    }

    private List<BlockPos> memberPositions() {
        FaceBasis basis = LedPanelMultiblockManager.toFaceBasis(getFacing());
        List<BlockPos> positions = new ArrayList<>(screenWidth * screenHeight);
        for (int v = 0; v < screenHeight; v++) {
            for (int u = 0; u < screenWidth; u++) {
                positions.add(worldPosition.offset(
                        basis.rx * u + basis.ux * v, basis.ry * u + basis.uy * v, basis.rz * u + basis.uz * v));
            }
        }
        return positions;
    }

    /** Applies everything except the URL. */
    public void applyConfiguration(UpdateVideotronPayload settings) {
        this.resolution = VideotronResolution.byOrdinal(settings.resolutionOrdinal());
        this.brightness = VideotronBrightness.byOrdinal(settings.brightnessOrdinal());
        this.pixelStyle = LedPixelStyle.byOrdinal(settings.pixelStyleOrdinal());
        this.volumePercent = SpatialAudioCalculator.clampVolume(settings.volumePercent());
        this.muted = settings.muted();
        RedstoneMode newMode = RedstoneMode.byOrdinal(settings.redstoneModeOrdinal());
        if (newMode != redstoneMode) {
            redstoneMode = newMode;
            redstoneSignal = UNKNOWN_SIGNAL;
            settlingSignal = UNKNOWN_SIGNAL;
            requestRedstoneUpdate();
        }
        if (!newMode.controlsPower()) {
            this.powered = settings.powered();
        }
        if (settings.triggerReload()) {
            this.reloadNonce++;
        }
        syncToClients();
    }

    /**
     * @param number from 1 to {@value RedstoneMode#MAX_SIGNAL}
     * @param url    checked address, or empty to clear the preset
     */
    public void setPreset(int number, String url) {
        if (presets[number - 1].equals(url)) {
            return;
        }
        presets[number - 1] = url;
        if (redstoneMode.presetFor(redstoneSignal) == number) {
            showPreset(number);
        }
        syncToClients();
    }

    /**
     * Has the redstone signal evaluated once it is stable.
     */
    void requestRedstoneUpdate() {
        requestRedstoneUpdate(REDSTONE_SETTLE_TICKS);
    }

    private void requestRedstoneUpdate(int delay) {
        if (redstoneMode != RedstoneMode.IGNORE && level != null && !level.isClientSide()
                && !level.getBlockTicks().hasScheduledTick(worldPosition, getBlockState().getBlock())) {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), delay);
        }
    }

    void updateRedstone() {
        if (redstoneMode == RedstoneMode.IGNORE || level == null) {
            return;
        }
        int signal = 0;
        for (BlockPos memberPos : memberPositions()) {
            if (!level.isLoaded(memberPos)) {
                requestRedstoneUpdate(REDSTONE_RETRY_TICKS); // The signal of that part is unknown
                return;
            }
            signal = Math.max(signal, level.getBestNeighborSignal(memberPos));
        }
        if (signal != settlingSignal) {
            settlingSignal = signal;
            requestRedstoneUpdate();
            return;
        }
        if (signal == redstoneSignal) {
            return;
        }
        redstoneSignal = signal;
        powered = redstoneMode.isPowered(signal, powered);
        showPreset(redstoneMode.presetFor(signal));
        syncToClients();
    }

    private void showPreset(int number) {
        String url = number == RedstoneMode.NO_PRESET ? "" : presets[number - 1];
        if (!url.isEmpty() && !PageAddresses.samePage(url, getUrl())
                && CraftronServerConfig.get().navigation().check(url) == NavigationRules.Verdict.ALLOWED) {
            VideotronServer.showPage(this, url);
        }
    }

    /**
     * Has the playback and scroll position saved with the chunk. They are sent separately, and change too often to
     * notify neighboring blocks like {@link #setChanged()} does.
     */
    public void markSharedStateChanged() {
        if (level != null) {
            level.blockEntityChanged(worldPosition);
        }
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
        output.putString(KEY_URL, shared.url());
        output.putInt(KEY_REVISION, shared.revision());
        if (shared.media() != null) {
            ValueOutput media = output.child(KEY_MEDIA);
            media.putBoolean(KEY_MEDIA_PLAYING, shared.media().playing());
            media.putDouble(KEY_MEDIA_TIME, shared.expectedTime(VideotronServer.now()));
            media.putDouble(KEY_MEDIA_RATE, shared.media().rate());
        }
        output.putInt(KEY_SCROLL_X, shared.scrollX());
        output.putInt(KEY_SCROLL_Y, shared.scrollY());
        output.putInt(KEY_RESOLUTION, resolution.ordinal());
        output.putInt(KEY_BRIGHTNESS, brightness.ordinal());
        output.putInt(KEY_PIXEL_STYLE, pixelStyle.ordinal());
        output.putBoolean(KEY_POWERED, powered);
        output.putInt(KEY_VOLUME, volumePercent);
        output.putBoolean(KEY_MUTED, muted);
        output.putInt(KEY_RELOAD_NONCE, reloadNonce);
        output.putInt(KEY_REDSTONE_MODE, redstoneMode.ordinal());
        output.putInt(KEY_REDSTONE_SIGNAL, redstoneSignal);
        ValueOutput.TypedOutputList<String> presetList = output.list(KEY_PRESETS, Codec.STRING);
        for (String preset : presets) {
            presetList.add(preset);
        }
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
        loadSharedState(input);
        this.resolution = VideotronResolution.byOrdinal(input.getIntOr(KEY_RESOLUTION, VideotronResolution.HD_1280x720.ordinal()));
        this.brightness = VideotronBrightness.byOrdinal(input.getIntOr(KEY_BRIGHTNESS, VideotronBrightness.VIVID.ordinal()));
        this.pixelStyle = LedPixelStyle.byOrdinal(input.getIntOr(KEY_PIXEL_STYLE, LedPixelStyle.SUBTLE.ordinal()));
        this.powered = input.getBooleanOr(KEY_POWERED, true);
        this.volumePercent = SpatialAudioCalculator.clampVolume(
                input.getIntOr(KEY_VOLUME, SpatialAudioCalculator.MAX_VOLUME_PERCENT));
        this.muted = input.getBooleanOr(KEY_MUTED, false);
        this.reloadNonce = input.getIntOr(KEY_RELOAD_NONCE, 0);
        this.redstoneMode = RedstoneMode.byOrdinal(input.getIntOr(KEY_REDSTONE_MODE, RedstoneMode.IGNORE.ordinal()));
        this.redstoneSignal = input.getIntOr(KEY_REDSTONE_SIGNAL, UNKNOWN_SIGNAL);
        Arrays.fill(presets, "");
        List<String> savedPresets = input.listOrEmpty(KEY_PRESETS, Codec.STRING).stream().toList();
        for (int i = 0; i < Math.min(presets.length, savedPresets.size()); i++) {
            presets[i] = savedPresets.get(i);
        }
    }

    private void loadSharedState(ValueInput input) {
        String url = UrlSanitizer.sanitize(input.getStringOr(KEY_URL, UrlSanitizer.DEFAULT_URL));
        int revision = input.getIntOr(KEY_REVISION, 0);
        // While a page stays the same, clients receive newer playback and scroll positions than this one separately
        if (sharedStateLoaded && revision == shared.revision() && url.equals(shared.url())) {
            return;
        }
        sharedStateLoaded = true;
        shared.mirrorPage(revision, url, input.read(KEY_AUTHOR, UUIDUtil.CODEC).orElse(null));
        input.child(KEY_MEDIA).ifPresent(media -> shared.mirrorPlayback(
                media.getBooleanOr(KEY_MEDIA_PLAYING, false),
                media.getDoubleOr(KEY_MEDIA_TIME, 0),
                media.getDoubleOr(KEY_MEDIA_RATE, 1),
                input.read(KEY_LEADER, UUIDUtil.CODEC).orElse(null),
                VideotronServer.now()
        ));
        shared.setScroll(input.getIntOr(KEY_SCROLL_X, 0), input.getIntOr(KEY_SCROLL_Y, 0));
    }

    @Override
    public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        tag.putString(KEY_URL, getPermittedUrl());
        if (shared.author() != null) {
            tag.store(KEY_AUTHOR, UUIDUtil.CODEC, shared.author());
        }
        if (shared.leader() != null) {
            tag.store(KEY_LEADER, UUIDUtil.CODEC, shared.leader());
        }
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
