package io.github.mnaputra.craftron.block;

import io.github.mnaputra.craftron.videotron.CurvedPanelFitter;
import io.github.mnaputra.craftron.videotron.MultiblockSolver.FaceBasis;
import io.github.mnaputra.craftron.videotron.PanelProfile;
import io.github.mnaputra.craftron.videotron.PanelProfile.Point;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Wall panel that bends a Videotron around corners and curves. It turns and shapes itself to continue the panels beside
 * it, see {@link CurvedPanelFitter}; {@link #FACING} and the direction to its right are the two sides it can be seen from.
 */
public class CurvedLedPanelBlock extends AbstractLedPanelBlock {
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<CurvedPanelShape> SHAPE = EnumProperty.create("shape", CurvedPanelShape.class);

    private static final int OUTLINE_STEPS = 4;
    private static final Map<PanelProfile, VoxelShape> OUTLINES = createOutlines();

    public CurvedLedPanelBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(SHAPE, CurvedPanelShape.OUTER_CURVE));
    }

    /** Adds what the item tells about placing the panel. */
    public static Item.Properties describe(Item.Properties properties) {
        Style style = Style.EMPTY.withColor(ChatFormatting.GRAY).withItalic(false);
        return properties.component(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("tooltip.craftron.curved_led_panel").withStyle(style),
                Component.translatable("tooltip.craftron.curved_led_panel.sneak").withStyle(style))));
    }

    /** Direction to the viewer's right when looking at a wall that faces this way. */
    static Direction rightOf(Direction facing) {
        return facing.getCounterClockWise();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SHAPE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        // The player looks between this direction and the one clockwise of it, and the panel must look back
        Direction viewer = Direction.fromYRot(context.getRotation() - 45).getClockWise().getOpposite();
        PanelProfile profile = CurvedPanelFitter.place(
                LedPanelMultiblockManager.surroundings(level),
                LedPanelMultiblockManager.toIntPos(context.getClickedPos()),
                LedPanelMultiblockManager.toFaceBasis(viewer),
                context.isSecondaryUseActive());
        return withProfile(defaultBlockState(), profile);
    }

    static BlockState withProfile(BlockState state, PanelProfile profile) {
        return state
                .setValue(FACING, Direction.getNearest(profile.facing().nx, 0, profile.facing().nz, Direction.NORTH))
                .setValue(SHAPE, CurvedPanelShape.of(profile.shape()));
    }

    static PanelProfile profileOf(BlockState state) {
        return new PanelProfile(state.getValue(SHAPE).shape(), LedPanelMultiblockManager.toFaceBasis(state.getValue(FACING)));
    }

    /** Commands and other mods may turn a panel in place. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide() && oldState.is(this) && oldState != state) {
            LedPanelMultiblockManager.rebuildAround(level, pos, oldState, state);
        }
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        if (mirror == Mirror.NONE) {
            return state;
        }
        // Left and right change places, so the side that was on the right becomes the facing
        return state.setValue(FACING, mirror.mirror(rightOf(state.getValue(FACING))));
    }

    @Override
    public boolean isFrontHit(BlockState state, LedPanelBlockEntity controller, Player player, BlockHitResult hit) {
        return controller.lookedAt(player.getEyePosition(), hit.getLocation()) != null;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return OUTLINES.get(profileOf(state));
    }

    @Override
    protected boolean useShapeForLightOcclusion(BlockState state) {
        return true;
    }

    /** Boxes that enclose the surface, so that everything on it can be aimed at. */
    private static Map<PanelProfile, VoxelShape> createOutlines() {
        Map<PanelProfile, VoxelShape> outlines = new HashMap<>();
        for (CurvedPanelShape shape : CurvedPanelShape.values()) {
            for (FaceBasis facing : PanelProfile.facings()) {
                PanelProfile profile = new PanelProfile(shape.shape(), facing);
                outlines.put(profile, profile.shape() == PanelProfile.Shape.INNER_CORNER
                        ? Shapes.block() : createOutline(profile, enclosedPath(profile)));
            }
        }
        return outlines;
    }

    private static List<Point> enclosedPath(PanelProfile profile) {
        if (profile.shape() != PanelProfile.Shape.SLANT) {
            return profile.path(OUTLINE_STEPS);
        }
        List<Point> points = new ArrayList<>();
        for (int i = 0; i <= OUTLINE_STEPS; i++) {
            points.add(new Point((double) i / OUTLINE_STEPS, 1 - (double) i / OUTLINE_STEPS));
        }
        return points;
    }

    private static VoxelShape createOutline(PanelProfile profile, List<Point> path) {
        VoxelShape outline = Shapes.empty();
        Point back = new Point(0, 0);
        for (int i = 1; i < path.size(); i++) {
            Point front = new Point(path.get(i).u(), path.get(i - 1).w());
            outline = Shapes.or(outline, Shapes.box(
                    Math.min(profile.worldX(back), profile.worldX(front)), 0,
                    Math.min(profile.worldZ(back), profile.worldZ(front)),
                    Math.max(profile.worldX(back), profile.worldX(front)), 1,
                    Math.max(profile.worldZ(back), profile.worldZ(front))));
        }
        return outline;
    }
}
