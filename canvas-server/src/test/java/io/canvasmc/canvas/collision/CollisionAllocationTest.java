package io.canvasmc.canvas.collision;

import ca.spottedleaf.moonrise.patches.collisions.CollisionUtil;
import ca.spottedleaf.moonrise.patches.collisions.shape.CollisionVoxelShape;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Compares the allocation free collision checks with the code that creates the moved shapes, boxes and vectors.
 * The random values cluster on the 1/16 block grid and the collision epsilon, where rounding differences would show.
 */
@Tag("Collision")
class CollisionAllocationTest {

    private static final int[] BLOCK_COORDINATES = {0, 1, -1, 15, -16, 319, -64, 29_999_999, -30_000_000};

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void collidedAlongVectorMatchesInstanceMethod() {
        final Random random = new Random(1L);
        for (int i = 0; i < 500_000; ++i) {
            final AABB box = randomBox(random);
            final double travelX = travel(random);
            final double travelY = travel(random);
            final double travelZ = travel(random);
            final AABB target = randomBox(random);
            assertEquals(
                box.collidedAlongVector(new Vec3(travelX, travelY, travelZ), List.of(target)),
                AABB.collidedAlongVector(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, travelX, travelY, travelZ, target.minX, target.minY, target.minZ, target.maxX, target.maxY, target.maxZ),
                () -> box + " travelling " + travelX + " " + travelY + " " + travelZ + " to " + target
            );
        }
    }

    @Test
    void unmovedShapeIntersectionMatchesMovedShape() {
        final Set<VoxelShape> shapes = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Block block : BuiltInRegistries.BLOCK) {
            for (final BlockState state : block.getStateDefinition().getPossibleStates()) {
                try {
                    shapes.add(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
                    shapes.add(state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
                } catch (final RuntimeException ignored) {
                    // shapes that need a real level or entity are not interesting here
                }
            }
        }

        final Random random = new Random(2L);
        for (final VoxelShape original : shapes) {
            for (int i = 0; i < 24; ++i) {
                final VoxelShape shape = random.nextBoolean() ? original : original.move(offset(random), offset(random), offset(random));
                final CollisionVoxelShape collisionShape = (CollisionVoxelShape)shape;
                final int x = BLOCK_COORDINATES[random.nextInt(BLOCK_COORDINATES.length)];
                final int y = BLOCK_COORDINATES[random.nextInt(BLOCK_COORDINATES.length)];
                final int z = BLOCK_COORDINATES[random.nextInt(BLOCK_COORDINATES.length)];
                final AABB box = randomBox(random).move(x, y, z);
                final String what = shape + " at " + x + " " + y + " " + z + " with " + box;

                // Entity#canvas$collideBlockedDownward: the shape offsets VoxelShape#move would give
                final VoxelShape moved = shape.move(x, y, z);
                final double offsetX = collisionShape.moonrise$offsetX() + (double)x == 0.0 ? 0.0 : collisionShape.moonrise$offsetX() + (double)x;
                final double offsetY = collisionShape.moonrise$offsetY() + (double)y == 0.0 ? 0.0 : collisionShape.moonrise$offsetY() + (double)y;
                final double offsetZ = collisionShape.moonrise$offsetZ() + (double)z == 0.0 ? 0.0 : collisionShape.moonrise$offsetZ() + (double)z;
                assertEquals(
                    CollisionUtil.voxelShapeIntersectNoEmpty(moved, box),
                    CollisionUtil.voxelShapeIntersectNoEmpty(shape, offsetX, offsetY, offsetZ, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ),
                    what
                );
                if (collisionShape.moonrise$getSingleAABBRepresentation() == null) {
                    for (final double move : new double[]{-1.0, -0.08, -CollisionUtil.COLLISION_EPSILON, CollisionUtil.COLLISION_EPSILON, 0.5}) {
                        assertEquals(
                            Double.doubleToRawLongBits(CollisionUtil.collideY(moved, box, move)),
                            Double.doubleToRawLongBits(CollisionUtil.collideYVoxel(shape, offsetX, offsetY, offsetZ, box, move)),
                            () -> what + " moving " + move
                        );
                    }
                }
                // Level#findSupportingBlock: the bounds of the box shifted by the block position
                assertEquals(
                    CollisionUtil.voxelShapeIntersectNoEmpty(shape, box.move(-(double)x, -(double)y, -(double)z)),
                    CollisionUtil.voxelShapeIntersectNoEmpty(
                        shape, collisionShape.moonrise$offsetX(), collisionShape.moonrise$offsetY(), collisionShape.moonrise$offsetZ(),
                        box.minX + -(double)x, box.minY + -(double)y, box.minZ + -(double)z, box.maxX + -(double)x, box.maxY + -(double)y, box.maxZ + -(double)z
                    ),
                    what
                );
            }
        }
    }

    @Test
    void boxBoundsMatchAABB() {
        final Random random = new Random(3L);
        final List<EntityType<?>> types = BuiltInRegistries.ENTITY_TYPE.stream().toList();
        for (int i = 0; i < 300_000; ++i) {
            final EntityDimensions dimensions = types.get(random.nextInt(types.size())).getDimensions().scale(random.nextBoolean() ? 1.0F : random.nextFloat() * 2.0F);
            final double x = BLOCK_COORDINATES[random.nextInt(BLOCK_COORDINATES.length)] + nearBoundary(random) - (random.nextBoolean() ? 0.0 : 1.0);
            final double y = BLOCK_COORDINATES[random.nextInt(BLOCK_COORDINATES.length)] + nearBoundary(random) - (random.nextBoolean() ? 0.0 : 1.0);
            final double z = BLOCK_COORDINATES[random.nextInt(BLOCK_COORDINATES.length)] + nearBoundary(random) - (random.nextBoolean() ? 0.0 : 1.0);
            final AABB box = dimensions.makeBoundingBox(x, y, z);

            // Entity.CanvasInsideBlockScan#boundingBoxAt
            final float halfWidth = dimensions.width() / 2.0F;
            final double[] bounds = {x - halfWidth, y, z - halfWidth, x + halfWidth, y + dimensions.height(), z + halfWidth};
            assertBounds(box, bounds, dimensions + " at " + x + " " + y + " " + z);

            // Entity#checkInsideBlocks: makeBoundingBox(to).deflate(1.0E-5F)
            for (int axis = 0; axis < 3; axis++) {
                final double min = bounds[axis] + (double)1.0E-5F;
                final double max = bounds[axis + 3] - (double)1.0E-5F;
                bounds[axis] = Math.min(min, max);
                bounds[axis + 3] = Math.max(min, max);
            }
            final AABB deflated = box.deflate(1.0E-5F);
            assertBounds(deflated, bounds, "deflated " + box);
            final BlockPos pos = BlockPos.containing(x + random.nextInt(3) - 1, y + random.nextInt(3) - 1, z + random.nextInt(3) - 1);
            assertEquals(deflated.intersects(pos), bounds[0] < pos.getX() + 1 && bounds[3] > pos.getX() && bounds[1] < pos.getY() + 1
                && bounds[4] > pos.getY() && bounds[2] < pos.getZ() + 1 && bounds[5] > pos.getZ(), () -> deflated + " and " + pos);

            // EntityFluidInteraction#update: getBoundingBox().deflate(0.001)
            assertBounds(box.deflate(0.001), new double[]{
                Math.min(box.minX + 0.001, box.maxX - 0.001), Math.min(box.minY + 0.001, box.maxY - 0.001), Math.min(box.minZ + 0.001, box.maxZ - 0.001),
                Math.max(box.minX + 0.001, box.maxX - 0.001), Math.max(box.minY + 0.001, box.maxY - 0.001), Math.max(box.minZ + 0.001, box.maxZ - 0.001)
            }, "fluid box of " + box);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void overriddenBoxMethodsAreDetected() throws ReflectiveOperationException {
        final Field field = Entity.class.getDeclaredField("CANVAS$DEFAULT_BOXES");
        field.setAccessible(true);
        final ClassValue<Boolean> defaultBoxes = (ClassValue<Boolean>)field.get(null);
        for (final Class<?> type : List.of(Boat.class, Pig.class, Zombie.class)) {
            assertEquals(true, defaultBoxes.get(type), type.getName());
        }
        for (final Class<?> type : List.of(Shulker.class, Interaction.class, WindCharge.class)) {
            assertEquals(false, defaultBoxes.get(type), type.getName());
        }
    }

    private static void assertBounds(final AABB expected, final double[] actual, final String what) {
        final double[] wanted = {expected.minX, expected.minY, expected.minZ, expected.maxX, expected.maxY, expected.maxZ};
        for (int i = 0; i < 6; i++) {
            assertEquals(Double.doubleToRawLongBits(wanted[i]), Double.doubleToRawLongBits(actual[i]), what + " bound " + i);
        }
    }

    private static double nearBoundary(final Random random) {
        final double base = random.nextInt(17) / 16.0;
        return switch (random.nextInt(7)) {
            case 0 -> base;
            case 1 -> base + CollisionUtil.COLLISION_EPSILON;
            case 2 -> base - CollisionUtil.COLLISION_EPSILON;
            case 3 -> Math.nextUp(base);
            case 4 -> Math.nextDown(base);
            case 5 -> base - 0.001;
            default -> random.nextDouble();
        };
    }

    private static AABB randomBox(final Random random) {
        return new AABB(
            nearBoundary(random) * 1.5 - 0.25, nearBoundary(random) * 1.5 - 0.25, nearBoundary(random) * 1.5 - 0.25,
            nearBoundary(random) * 1.5 - 0.25, nearBoundary(random) * 1.5 - 0.25, nearBoundary(random) * 1.5 - 0.25
        );
    }

    private static double travel(final Random random) {
        return switch (random.nextInt(5)) {
            case 0 -> 0.0;
            case 1 -> (random.nextBoolean() ? 1.0 : -1.0) * CollisionUtil.COLLISION_EPSILON;
            case 2 -> -0.04;
            default -> random.nextDouble() * 2.0 - 1.0;
        };
    }

    private static double offset(final Random random) {
        return random.nextBoolean() ? random.nextInt(9) - 4 : (random.nextInt(33) - 16) / 16.0;
    }
}
