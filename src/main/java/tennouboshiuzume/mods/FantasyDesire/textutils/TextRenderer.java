package tennouboshiuzume.mods.FantasyDesire.textutils;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;

/** 将文档转换为固定相位的原版 Component 回退，动画由 Tooltip 绘制阶段计算。 */
public final class TextRenderer {
    private TextRenderer() {
    }

    public static MutableComponent renderFallback(RichTextDocument document) {
        MutableComponent result = Component.empty();
        for (RichTextDocument.Glyph glyph : document.glyphs()) {
            // 固定动画相位并完整展示打字机文本，避免 HUD 将样式变化误判为名称变化。
            GlyphVisual visual = TextEffectEngine.evaluateMain(glyph, 0.0, Double.MAX_VALUE);
            if (!visual.visible()) {
                continue;
            }
            MutableComponent character = Component.literal(new String(Character.toChars(glyph.codePoint())));
            character.setStyle(visual.style().withColor(TextColor.fromRgb(visual.color())));
            result.append(character);
        }
        return result;
    }
}
