package com.fundamentum.flail;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Transformation;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockModelRotation;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.ModelRenderProperties;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ResolvableModel;
import net.minecraft.client.resources.model.ResolvedModel;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.client.resources.model.sprite.TextureSlots;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The {@code fundamentum:flail_parts} item model: a flail drawn from the models its {@code parts} block names, each link
 * and the head riding its own segment of a small chain that swings in the world ({@link FlailChain}), pinned at the
 * anchor wherever the hand puts it. In the inventory, on the ground and in item frames the {@code still} model (or the
 * rest pose) is drawn.
 *
 * <p>Item definition: {@code {"type": "fundamentum:flail_parts", "models": ["<ns>:item/...", ...]}} lists every model the
 * flail's parts block names (base, still, links, head) so they are baked; the first is drawn when the item has no flail
 * entry. Everything else (pivots, lengths, springs) comes from the flail's data, so a datapack can retune it.
 */
public final class FlailPartsModel implements ItemModel {
    public static final Identifier TYPE_ID = Identifier.fromNamespaceAndPath("fundamentum", "flail_parts");
    private static final Logger LOGGER = LogUtils.getLogger();
    /** A pose scaled above this (blocks per model unit) is a GUI doll (the inventory player): drawn at rest. */
    static final float DOLL_SCALE = 4.0F;
    /** A gap longer than this (seconds) or an anchor jump longer than {@link #JUMP} blocks puts the chain back at rest. */
    static final double GAP = 0.25, JUMP = 4.0;
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    /** One baked model: its quads and render properties. */
    record Baked(ItemQuads quads, ModelRenderProperties properties, Vector3fc[] extents) {
    }

    /** One part ready to draw: quads, its joint in its own model, its turn from model axis to rest direction. */
    record Piece(@Nullable ItemQuads quads, Vector3fc pivot, Quaternionf restTurn, Vector3fc restDir) {
    }

    /** A parts block turned into model units (1 a block) and baked quads. */
    record Prepared(FlailParts parts, Vector3fc[] points, List<Piece> pieces, @Nullable Vector3fc[] keepOut, float keepOutRadius) {
    }

    /** One holder's chain in one display (each hand, first and third person). */
    static final class Motion {
        @Nullable FlailChain sim;
        @Nullable FlailParts parts;
        float scale;
        long last;
    }

    record Arg(Prepared prepared, @Nullable Motion motion, ItemDisplayContext context, ItemStackRenderState.FoilType foil) {
    }

    private final Map<String, Baked> baked;
    private final Baked first;
    private final Matrix4fc transformation;
    private final Renderer renderer = new Renderer();
    private final Vector3fc[] allExtents;
    private final Map<FlailParts, Prepared> prepared = new WeakHashMap<>();
    private final Map<Object, Map<ItemDisplayContext, Motion>> motion = new WeakHashMap<>();

    FlailPartsModel(Map<String, Baked> baked, Baked first, Matrix4fc transformation) {
        this.baked = baked;
        this.first = first;
        this.transformation = transformation;
        List<BakedQuad> all = new ArrayList<>();
        for (Baked b : baked.values()) {
            all.addAll(b.quads().all());
        }
        this.allExtents = CuboidItemModelWrapper.computeExtents(all);
    }

    @Override
    public void update(ItemStackRenderState output, ItemStack item, ItemModelResolver resolver, ItemDisplayContext ctx,
                       @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
        output.appendModelIdentityElement(this);
        ItemStackRenderState.FoilType foil = item.hasFoil() ? ItemStackRenderState.FoilType.STANDARD : ItemStackRenderState.FoilType.NONE;
        if (foil != ItemStackRenderState.FoilType.NONE) {
            output.setAnimated();
            output.appendModelIdentityElement(foil);
        }
        FlailSpec spec = Flails.spec(item);
        FlailParts parts = spec == null ? null : spec.parts;
        if (parts == null) {
            layer(output, first, ctx, foil);
            return;
        }
        output.appendModelIdentityElement(parts);
        boolean still = owner == null || ctx == ItemDisplayContext.GUI || ctx == ItemDisplayContext.GROUND || ctx == ItemDisplayContext.FIXED;
        Baked stillModel = parts.still.isEmpty() ? null : model(parts.still);
        if (still && stillModel != null) {
            layer(output, stillModel, ctx, foil);
            return;
        }
        Baked base = model(parts.base);
        if (base == null) {
            base = first;
        }
        layer(output, base, ctx, foil);
        Motion m = null;
        Object key = owner instanceof ItemOwner.OffsetFromOwner o ? o.owner() : owner;
        if (!still && key != null) {
            synchronized (motion) {
                m = motion.computeIfAbsent(key, k -> new HashMap<>()).computeIfAbsent(ctx, c -> new Motion());
            }
            output.setAnimated();
        }
        Prepared p;
        synchronized (prepared) {
            p = prepared.computeIfAbsent(parts, this::prepare);
        }
        ItemStackRenderState.LayerRenderState chain = output.newLayer();
        chain.setFoilType(foil);
        chain.setExtents(() -> allExtents);
        chain.setLocalTransform(transformation);
        base.properties().applyToLayer(chain, ctx);
        chain.setupSpecialModel(renderer, new Arg(p, m, ctx, foil));
    }

    private void layer(ItemStackRenderState output, Baked b, ItemDisplayContext ctx, ItemStackRenderState.FoilType foil) {
        ItemStackRenderState.LayerRenderState layer = output.newLayer();
        layer.setFoilType(foil);
        layer.setExtents(b::extents);
        layer.setLocalTransform(transformation);
        b.properties().applyToLayer(layer, ctx);
        layer.setQuads(b.quads());
    }

    private @Nullable Baked model(String id) {
        Identifier parsed = Identifier.tryParse(id);
        Baked b = parsed == null ? null : baked.get(parsed.toString());
        if (b == null && WARNED.add(id)) {
            LOGGER.warn("Flail part model {} is not in its item definition's \"models\" list, so it was never baked", id);
        }
        return b;
    }

    private Prepared prepare(FlailParts parts) {
        double[][] rest = parts.restPoints();
        int n = parts.count();
        Vector3fc[] pts = new Vector3fc[n + 1];
        for (int k = 0; k <= n; k++) {
            pts[k] = new Vector3f((float) rest[k][0], (float) rest[k][1], (float) rest[k][2]).div(16.0F);
        }
        List<Piece> pieces = new ArrayList<>(n);
        for (int k = 0; k < n; k++) {
            FlailParts.Part part = parts.segment(k);
            Vector3f restDir = new Vector3f(pts[k + 1]).sub(pts[k]);
            if (restDir.lengthSquared() < 1e-12F) {
                restDir.set(0, -1, 0);
            }
            restDir.normalize();
            Vector3f axis = new Vector3f((float) part.axis()[0], (float) part.axis()[1], (float) part.axis()[2]).normalize();
            Vector3f pivot = new Vector3f((float) part.pivot()[0], (float) part.pivot()[1], (float) part.pivot()[2]).div(16.0F);
            Baked b = model(part.model());
            pieces.add(new Piece(b == null ? null : b.quads(), pivot, new Quaternionf().rotationTo(axis, restDir), restDir));
        }
        Vector3fc[] keep = null;
        float radius = 0;
        if (parts.keepOut != null) {
            double[] a = parts.keepOut.from(), b = parts.keepOut.to();
            keep = new Vector3fc[] {new Vector3f((float) a[0], (float) a[1], (float) a[2]).div(16.0F),
                new Vector3f((float) b[0], (float) b[1], (float) b[2]).div(16.0F)};
            radius = (float) parts.keepOut.radius() / 16.0F;
        }
        return new Prepared(parts, pts, pieces, keep, radius);
    }

    final class Renderer implements SpecialModelRenderer<Arg> {
        @Override
        public void submit(@Nullable Arg arg, PoseStack poseStack, SubmitNodeCollector collector, int light, int overlay,
                           boolean foil, int outlineColor) {
            if (arg == null) {
                return;
            }
            Prepared p = arg.prepared();
            Vector3f[] now = current(p, arg.motion(), new Matrix4f(poseStack.last().pose()));
            for (int i = 0; i < p.pieces().size(); i++) {
                Piece piece = p.pieces().get(i);
                if (piece.quads() == null) {
                    continue;
                }
                Vector3f dir = new Vector3f(now[i + 1]).sub(now[i]);
                Quaternionf turn = dir.lengthSquared() < 1e-12F ? new Quaternionf() : new Quaternionf().rotationTo(piece.restDir(), dir.normalize());
                poseStack.pushPose();
                poseStack.translate(now[i].x(), now[i].y(), now[i].z());
                poseStack.rotate(turn);
                poseStack.rotate(piece.restTurn());
                poseStack.translate(-piece.pivot().x(), -piece.pivot().y(), -piece.pivot().z());
                collector.submitItem(poseStack, arg.context(), light, overlay, outlineColor,
                    ItemStackRenderState.LayerRenderState.EMPTY_TINTS, piece.quads(), arg.foil());
                poseStack.popPose();
            }
        }

        /** The joints this frame in model units: stepped in the world, or the rest pose with no holder or in a GUI. */
        Vector3f[] current(Prepared p, @Nullable Motion m, Matrix4f pose) {
            Vector3fc[] points = p.points();
            int n = points.length;
            Vector3f[] out = new Vector3f[n];
            float scale = pose.getScale(new Vector3f()).x();
            if (m == null || !(scale > 1e-6F) || scale > DOLL_SCALE) {
                for (int i = 0; i < n; i++) {
                    out[i] = new Vector3f(points[i]);
                }
                return out;
            }
            Vec3 cam = Minecraft.getInstance().gameRenderer.mainCamera().position();
            double[] world = new double[3 * n];
            Vector3f t = new Vector3f();
            for (int i = 0; i < n; i++) {
                pose.transformPosition(points[i], t);
                world[3 * i] = t.x() + cam.x;
                world[3 * i + 1] = t.y() + cam.y;
                world[3 * i + 2] = t.z() + cam.z;
            }
            long time = System.nanoTime();
            FlailChain sim = m.sim;
            if (sim == null || m.parts != p.parts() || Math.abs(m.scale - scale) > 0.05F * scale) {
                double[] lengths = new double[n - 1];
                for (int i = 0; i < n - 1; i++) {
                    double dx = world[3 * i + 3] - world[3 * i], dy = world[3 * i + 4] - world[3 * i + 1], dz = world[3 * i + 5] - world[3 * i + 2];
                    lengths[i] = Math.max(1e-4, Math.sqrt(dx * dx + dy * dy + dz * dz));
                }
                sim = FlailChain.of(p.parts(), lengths);
                m.sim = sim;
                m.parts = p.parts();
                m.scale = scale;
            }
            double dt = (time - m.last) / 1e9;
            double jx = world[0] - sim.x(0), jy = world[1] - sim.y(0), jz = world[2] - sim.z(0);
            if (!sim.ready() || dt > GAP || dt < 0 || jx * jx + jy * jy + jz * jz > JUMP * JUMP) {
                sim.place(world);
            } else {
                sim.restShape(world);
                Vector3fc[] keep = p.keepOut();
                if (keep != null) {
                    Vector3f a = pose.transformPosition(keep[0], new Vector3f());
                    Vector3f b = pose.transformPosition(keep[1], new Vector3f());
                    sim.capsule(a.x() + cam.x, a.y() + cam.y, a.z() + cam.z, b.x() + cam.x, b.y() + cam.y, b.z() + cam.z, p.keepOutRadius() * scale);
                }
                sim.advance(world[0], world[1], world[2], dt);
            }
            m.last = time;
            Matrix4f back = pose.invert(new Matrix4f());
            for (int i = 0; i < n; i++) {
                out[i] = back.transformPosition(new Vector3f((float) (sim.x(i) - cam.x), (float) (sim.y(i) - cam.y), (float) (sim.z(i) - cam.z)));
            }
            out[0].set(points[0]);
            return out;
        }

        @Override
        public void getExtents(Consumer<Vector3fc> output) {
            for (Vector3fc v : allExtents) {
                output.accept(v);
            }
        }

        @Override
        public @Nullable Arg extractArgument(ItemStack stack) {
            return null;
        }
    }

    /** The item definition: every model the parts block names, and an optional transformation. */
    public record Unbaked(List<Identifier> models, Optional<Transformation> transformation) implements ItemModel.Unbaked {
        public static final MapCodec<Unbaked> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Identifier.CODEC.listOf().fieldOf("models").forGetter(Unbaked::models),
            Transformation.EXTENDED_CODEC.optionalFieldOf("transformation").forGetter(Unbaked::transformation)
        ).apply(i, Unbaked::new));

        @Override
        public void resolveDependencies(ResolvableModel.Resolver resolver) {
            for (Identifier m : models) {
                resolver.markDependency(m);
            }
        }

        @Override
        public ItemModel bake(ItemModel.BakingContext context, Matrix4fc transformation) {
            Matrix4fc t = Transformation.compose(transformation, this.transformation);
            if (models.isEmpty()) {
                return context.missingItemModel(t);
            }
            ModelBaker baker = context.blockModelBaker();
            Map<String, Baked> baked = new LinkedHashMap<>();
            Baked first = null;
            for (Identifier id : models) {
                ResolvedModel model = baker.getModel(id);
                TextureSlots slots = model.getTopTextureSlots();
                List<BakedQuad> quads = model.bakeTopGeometry(slots, baker, BlockModelRotation.IDENTITY).getAll();
                Baked b = new Baked(ItemQuads.split(quads), ModelRenderProperties.fromResolvedModel(baker, model, slots), CuboidItemModelWrapper.computeExtents(quads));
                baked.put(id.toString(), b);
                if (first == null) {
                    first = b;
                }
            }
            return new FlailPartsModel(baked, first, t);
        }

        @Override
        public MapCodec<Unbaked> type() {
            return MAP_CODEC;
        }
    }
}
