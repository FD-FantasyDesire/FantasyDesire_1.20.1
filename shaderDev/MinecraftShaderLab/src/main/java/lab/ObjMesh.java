package lab;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.util.zip.GZIPInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/** 通用 OBJ 输入：只读取几何与 UV，纹理仍由预览配置绑定，不执行 MTL。 */
final class ObjMesh {
    private static final int MAX_VERTICES = 1_000_000;

    static Mesh load(Project project, JsonObject config, int copies) throws IOException {
        String name = config.get("model").getAsString();
        String selected = Project.string(config, "group", "");
        Project.Resource resource = project.resource(name, name.contains(":") ? null : project.input.getParent());
        List<Vector3f> positions = new ArrayList<>(), normals = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        List<float[]> textures = new ArrayList<>();
        List<Mesh.Vertex> vertices = new ArrayList<>();
        String group = "";
        int lineNumber = 0;
        try {
            byte[] bytes=resource.bytes();
            if(name.endsWith(".gz"))try(var gzip=new GZIPInputStream(new ByteArrayInputStream(bytes))){
                bytes=gzip.readNBytes(64*1024*1024+1);
                if(bytes.length>64*1024*1024)throw new IOException("解压 OBJ 超过 64 MiB");
            }
            for (String raw : new String(bytes, StandardCharsets.UTF_8).split("\\R")) {
                lineNumber++;
                String line = raw.split("#", 2)[0].trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+");
                switch (parts[0]) {
                    case "v" -> {
                        positions.add(vector(parts));
                        // 通用 OBJ 顶点色扩展：v x y z r g b [a]，通道使用 [0,1]。
                        if (parts.length != 4 && parts.length != 5 && parts.length != 7 && parts.length != 8)
                            throw new IOException("顶点需要 xyz 或 xyz rgb[a]");
                        colors.add(parts.length >= 7 ? (parts.length == 8 ? channel(parts[7]) : 255) << 24
                                | channel(parts[4]) << 16 | channel(parts[5]) << 8 | channel(parts[6]) : 0xffffffff);
                    }
                    case "vn" -> normals.add(vector(parts));
                    // Minecraft OBJ 的纹理原点与文件相反。
                    case "vt" -> textures.add(new float[]{finite(parts[1]), 1 - finite(parts[2])});
                    case "g", "o" -> group = parts.length > 1 ? parts[1] : "";
                    case "f" -> {
                        if (!selected.isEmpty() && !selected.equals(group)) continue;
                        if (parts.length < 4 || parts.length > 5) throw new IOException("仅支持三角形与凸四边形");
                        Vector3f[] p = new Vector3f[parts.length - 1], n = new Vector3f[p.length];
                        float[][] uv = new float[p.length][2];
                        int[] color = new int[p.length];
                        float averageU = 0, averageV = 0;
                        for (int i = 0; i < p.length; i++) {
                            String[] ids = parts[i + 1].split("/", -1);
                            p[i] = positions.get(index(ids[0], positions.size()));
                            color[i] = colors.get(index(ids[0], positions.size()));
                            if (ids.length > 1 && !ids[1].isEmpty()) uv[i] = textures.get(index(ids[1], textures.size())).clone();
                            if (ids.length > 2 && !ids[2].isEmpty()) n[i] = normals.get(index(ids[2], normals.size()));
                            averageU += uv[i][0] / p.length;
                            averageV += uv[i][1] / p.length;
                        }
                        Vector3f faceNormal = new Vector3f(p[1]).sub(p[0]).cross(new Vector3f(p[2]).sub(p[0]));
                        if (faceNormal.lengthSquared() < 1e-20f) throw new IOException("退化面片");
                        faceNormal.normalize();
                        for (int i = 0; i < p.length; i++) {
                            // 与 SlashBlade Face 的 UV 内缩一致，避免纹理边界串色。
                            uv[i][0] += uv[i][0] > averageU ? -.0005f : .0005f;
                            uv[i][1] += uv[i][1] > averageV ? -.0005f : .0005f;
                        }
                        for (int triangle = 1; triangle < p.length - 1; triangle++) {
                            for (int i : new int[]{0, triangle, triangle + 1}) {
                                Vector3f normal = n[i] == null ? faceNormal : n[i];
                                vertices.add(new Mesh.Vertex(p[i].x, p[i].y, p[i].z, uv[i][0], uv[i][1], normal.x, normal.y, normal.z, color[i]));
                            }
                        }
                        if ((long) vertices.size() * copies > MAX_VERTICES) throw new IOException("OBJ 批次最多一百万个顶点");
                    }
                    default -> { /* MTL、平滑组等信息不参与本工具的资源绑定。 */ }
                }
                if (positions.size() > MAX_VERTICES || normals.size() > MAX_VERTICES || textures.size() > MAX_VERTICES) throw new IOException("OBJ 输入过大");
            }
        } catch (RuntimeException | IOException e) {
            throw new IOException("OBJ 无效: " + name + "，第 " + lineNumber + " 行：" + e.getMessage(), e);
        }
        if (vertices.isEmpty()) throw new IOException("OBJ 未找到可绘制面片，group=" + selected);
        Mesh mesh = new Mesh();
        for (int i = 0; i < copies; i++) mesh.vertices.addAll(vertices);
        return mesh;
    }

    private static Vector3f vector(String[] parts) throws IOException {
        return new Vector3f(finite(parts[1]), finite(parts[2]), finite(parts[3]));
    }

    private static float finite(String value) throws IOException {
        float result = Float.parseFloat(value);
        if (!Float.isFinite(result)) throw new IOException("坐标不得为 NaN / Infinity");
        return result;
    }

    private static int channel(String value) throws IOException {
        float c = finite(value);
        if (c < 0 || c > 1) throw new IOException("OBJ 顶点色必须位于 [0,1]");
        return Math.round(c * 255);
    }

    private static int index(String value, int size) throws IOException {
        int index = Integer.parseInt(value);
        int resolved = index > 0 ? index - 1 : size + index;
        if (index == 0 || resolved < 0 || resolved >= size) throw new IOException("OBJ 索引越界: " + value);
        return resolved;
    }
}
