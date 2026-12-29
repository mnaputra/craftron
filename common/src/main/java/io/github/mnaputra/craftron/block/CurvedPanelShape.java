package io.github.mnaputra.craftron.block;

import io.github.mnaputra.craftron.videotron.PanelProfile.Shape;
import net.minecraft.util.StringRepresentable;

/**
 * Block state values for the {@link Shape shapes} of a {@link CurvedLedPanelBlock}.
 */
public enum CurvedPanelShape implements StringRepresentable {
    OUTER_CURVE("outer_curve", Shape.OUTER_CURVE),
    OUTER_CORNER("outer_corner", Shape.OUTER_CORNER),
    SLANT("slant", Shape.SLANT),
    INNER_CURVE("inner_curve", Shape.INNER_CURVE),
    INNER_CORNER("inner_corner", Shape.INNER_CORNER);

    private final String name;
    private final Shape shape;

    CurvedPanelShape(String name, Shape shape) {
        this.name = name;
        this.shape = shape;
    }

    public Shape shape() {
        return shape;
    }

    public static CurvedPanelShape of(Shape shape) {
        for (CurvedPanelShape value : values()) {
            if (value.shape == shape) {
                return value;
            }
        }
        throw new IllegalArgumentException("Not a curved panel: " + shape);
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    @Override
    public String toString() {
        return name;
    }
}
