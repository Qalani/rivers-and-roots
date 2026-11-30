package dev.riversandroots.client.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.MeshBuilder;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.ModelBakeSettings;
import net.minecraft.client.render.model.json.ModelOverrideList;
import net.minecraft.client.render.model.json.ModelTransformation;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.SpriteIdentifier;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Prebaked free-rotation geometry with precise Fabric normals and complete vanilla fallback quads. */
final class BeaverLodgeBakedModel implements BakedModel {
    static final Identifier BLOCK_ATLAS = Identifier.ofVanilla("textures/atlas/blocks.png");
    private final BakedModel metadata;
    private final Sprite particle;
    private final List<BakedQuad> quads;
    private final @Nullable Mesh mesh;

    BeaverLodgeBakedModel(
            BeaverLodgeMesh source,
            BakedModel metadata,
            ModelBakeSettings settings,
            Function<SpriteIdentifier, Sprite> textureGetter) {
        this.metadata = metadata;
        Map<String, Sprite> sprites = new HashMap<>();
        source.textures.forEach((material, id) -> {
            Sprite sprite = textureGetter.apply(new SpriteIdentifier(BLOCK_ATLAS, id));
            if (sprite == null
                    || !sprite.getAtlasId().equals(BLOCK_ATLAS)
                    || !sprite.getContents().getId().equals(id))
                throw new IllegalStateException("Rivers and Roots lodge material '" + material + "' could not resolve "
                        + id + " on the block atlas");
            sprites.put(material, sprite);
        });
        particle = sprites.get(source.particle);
        Renderer renderer = RendererAccess.INSTANCE.getRenderer();
        MeshBuilder builder = renderer == null ? null : renderer.meshBuilder();
        QuadEmitter emitter = builder == null ? null : builder.getEmitter();
        RenderMaterial shaded = renderer == null
                ? null
                : renderer.materialFinder().disableDiffuse(false).find();
        RenderMaterial unshaded = renderer == null
                ? null
                : renderer.materialFinder().disableDiffuse(true).find();
        Matrix4f transform = new Matrix4f(settings.getRotation().getMatrix());
        Matrix3f normalTransform = new Matrix3f(transform).invert().transpose();
        List<BakedQuad> baked = new ArrayList<>(source.faces.size());
        for (BeaverLodgeMesh.Face face : source.faces) {
            Sprite sprite = sprites.get(face.material());
            Vector3f normal = normalTransform.transform(face.normal().vector()).normalize();
            Direction direction = Direction.getFacing(normal.x, normal.y, normal.z);
            int[] vertices = new int[32];
            float meanU = 0, meanV = 0;
            for (var uv : face.uv()) {
                meanU += uv.u() / 4;
                meanV += uv.v() / 4;
            }
            float shrink = sprite.getAnimationFrameDelta();
            if (emitter != null)
                emitter.material(face.shade() ? shaded : unshaded)
                        .colorIndex(-1)
                        .cullFace(null)
                        .nominalFace(direction);
            for (int vertex = 0; vertex < 4; vertex++) {
                Vector3f point =
                        face.vertices().get(vertex).vector().mul(1 / 16f).sub(.5f, .5f, .5f);
                transform.transformPosition(point);
                point.add(.5f, .5f, .5f);
                var uv = face.uv().get(vertex);
                float u = sprite.getFrameU(MathHelper.lerp(shrink, uv.u(), meanU) / 16),
                        v = sprite.getFrameV(MathHelper.lerp(shrink, uv.v(), meanV) / 16);
                int start = vertex * 8;
                vertices[start] = Float.floatToRawIntBits(point.x);
                vertices[start + 1] = Float.floatToRawIntBits(point.y);
                vertices[start + 2] = Float.floatToRawIntBits(point.z);
                vertices[start + 3] = -1;
                vertices[start + 4] = Float.floatToRawIntBits(u);
                vertices[start + 5] = Float.floatToRawIntBits(v);
                vertices[start + 6] = 0;
                vertices[start + 7] = packNormal(normal);
                if (emitter != null)
                    emitter.pos(vertex, point)
                            .color(vertex, -1)
                            .uv(vertex, u, v)
                            .lightmap(vertex, 0)
                            .normal(vertex, normal);
            }
            baked.add(new BakedQuad(vertices, -1, direction, sprite, face.shade()));
            if (emitter != null) emitter.emit();
        }
        quads = List.copyOf(baked);
        mesh = builder == null ? null : builder.build();
    }

    private static int packNormal(Vector3f normal) {
        return Math.round(normal.x * 127) & 255
                | (Math.round(normal.y * 127) & 255) << 8
                | (Math.round(normal.z * 127) & 255) << 16;
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, Random random) {
        return side == null ? quads : List.of();
    }

    @Override
    public boolean useAmbientOcclusion() {
        return metadata.useAmbientOcclusion();
    }

    @Override
    public boolean hasDepth() {
        return true;
    }

    @Override
    public boolean isSideLit() {
        return metadata.isSideLit();
    }

    @Override
    public boolean isBuiltin() {
        return false;
    }

    @Override
    public Sprite getParticleSprite() {
        return particle;
    }

    @Override
    public ModelTransformation getTransformation() {
        return metadata.getTransformation();
    }

    @Override
    public ModelOverrideList getOverrides() {
        return metadata.getOverrides();
    }

    @Override
    public boolean isVanillaAdapter() {
        return mesh == null;
    }

    @Override
    public void emitBlockQuads(
            BlockRenderView blockView,
            BlockState state,
            BlockPos pos,
            Supplier<Random> randomSupplier,
            RenderContext context) {
        if (mesh != null) mesh.outputTo(context.getEmitter());
        else BakedModel.super.emitBlockQuads(blockView, state, pos, randomSupplier, context);
    }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<Random> randomSupplier, RenderContext context) {
        if (mesh != null) mesh.outputTo(context.getEmitter());
        else BakedModel.super.emitItemQuads(stack, randomSupplier, context);
    }
}
