package tennouboshiuzume.mods.FantasyDesire.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import java.util.ArrayList;
import java.util.List;

/** 正式着色器的几何输入契约：极端视角、退化轴、UV 域与世界尺寸，不启动 OpenGL。 */
public final class TwinBladeVisualCheck {
    public static void main(String[] args) {
        Counter vertices = new Counter();
        PoseStack pose = new PoseStack();
        int frames = 0;
        for (float yaw : new float[] { 0, 90, 180 }) {
            for (float pitch : new float[] { -90, 0, 90 }) {
                var basis = TwinBladeDuelVisuals.cameraBasis(new Quaternionf().rotationYXZ(
                        (float) Math.toRadians(yaw), (float) Math.toRadians(pitch), 0));
                if (Math.abs(basis.right().dot(basis.up())) > 1e-6
                        || Math.abs(basis.right().length()-1) > 1e-6 || Math.abs(basis.up().length()-1) > 1e-6)
                    throw new AssertionError("相机承载面不正交");
                for (Vec3 axis : new Vec3[] { basis.right(), basis.up(), new Vec3(0,1,0), new Vec3(0,0,1) }) {
                    for (Vec3 middle : new Vec3[] { Vec3.ZERO, axis.scale(10), new Vec3(10,15,-8) }) {
                        Vec3 side = TwinBladeDuelVisuals.beamSide(axis, middle, basis);
                        if (Math.abs(side.dot(axis)) > 1e-6 || Math.abs(side.length()-1) > 1e-6)
                            throw new AssertionError("沿轴观察产生退化能流面");
                    }
                }
                for (Vec3 center : new Vec3[] { Vec3.ZERO, new Vec3(0,40,0), new Vec3(-20,0,0) }) {
                    for (float radius : new float[] { 0.45F, 2.6F, 33.6F }) {
                        vertices.reset();
                        TwinBladeDuelVisuals.quadGeometry(pose.last().pose(), vertices, center,
                                basis.right(), basis.up(), radius, radius, 0x49DFFF, 0.5F);
                        vertices.verify(center, radius);
                        frames++;
                    }
                }
            }
        }
        System.out.println("TwinBlade shader geometry contracts passed: " + frames + " frames");
    }

    private static final class Counter implements VertexConsumer {
        private final List<Vec3> points = new ArrayList<>();
        private final List<String> uv = new ArrayList<>();
        void reset() { points.clear(); uv.clear(); }
        void verify(Vec3 center, float radius) {
            if (points.size()!=4 || uv.size()!=4 || uv.stream().distinct().count()!=4)
                throw new AssertionError("必须提交完整且带 UV 的四边形");
            Vec3 average = points.stream().reduce(Vec3.ZERO, Vec3::add).scale(0.25);
            if (average.distanceTo(center)>1e-5) throw new AssertionError("承载面中心偏移");
            for (Vec3 p : points) if (Math.abs(p.distanceTo(center)-radius*Math.sqrt(2))>1e-4)
                throw new AssertionError("着色器 Extent 与世界尺寸不同");
        }
        @Override public VertexConsumer vertex(double x,double y,double z) {
            if (!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))
                throw new AssertionError("非法几何坐标");
            points.add(new Vec3(x,y,z)); return this;
        }
        @Override public VertexConsumer uv(float u,float v) {
            if (Math.abs(u)!=1||Math.abs(v)!=1) throw new AssertionError("程序化 UV 域必须为 [-1,1]");
            uv.add(u+","+v); return this;
        }
        @Override public VertexConsumer color(int r,int g,int b,int a) { return this; }
        @Override public void endVertex() { }
        @Override public VertexConsumer overlayCoords(int u,int v) { return this; }
        @Override public VertexConsumer uv2(int u,int v) { return this; }
        @Override public VertexConsumer normal(float x,float y,float z) { return this; }
        @Override public void defaultColor(int r,int g,int b,int a) { throw new AssertionError("禁止默认颜色"); }
        @Override public void unsetDefaultColor() { }
    }
}
