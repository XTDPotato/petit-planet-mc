package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;

final class LucaRenderer {
    // Rim, recessed outline, enamel, highlight, star shadow and milled edge.
    private static final int[] COLORS = {0xffffdb43, 0xffa9550b, 0xffffbc19, 0xfffff4a2, 0xffe78207, 0xffffa715};
    static int tint(int index) { return index >= 0 && index < COLORS.length ? COLORS[index] : -1; }

    static void label(PoseStack pose, MultiBufferSource buffers, Font font, Component name) {
        var text = name.copy().withStyle(net.minecraft.ChatFormatting.BOLD);
        float half = font.width(text) / 2f;
        var matrix = pose.last().pose();
        var out = buffers.getBuffer(RenderType.textBackground());
        for (int row = -4; row < 13; row++) {
            int edge = Math.min(row+4, 12-row);
            float w = half + (edge == 0 ? 2 : edge == 1 ? 4 : edge == 2 ? 5 : 6);
            rect(out, matrix, -w, row, w, row+1, 0xfff3efda);
        }
        for (int i=0; i<3; i++) rect(out, matrix, i-3, 13+i, 3-i, 14+i, 0xfff3efda);
        pose.translate(0,0,.12);
        font.drawInBatch(text, -half, 0, 0xff5c462e, false, matrix, buffers,
                Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }

    static void glints(PoseStack pose, MultiBufferSource buffers, float age) {
        var out = buffers.getBuffer(RenderType.textBackground());
        for (int i=0; i<3; i++) {
            float pulse = (float)Math.sin((age + i*13) * Math.PI / 19);
            if (pulse <= .1f) continue;
            for (int side : new int[]{-1,1}) {
                pose.pushPose();
                pose.translate(i==0 ? -.27 : i==1 ? .16 : .03, i==0 ? .06 : i==1 ? -.12 : .29, side*.036);
                pose.scale(side*pulse/64, -pulse/64, 1);
                var matrix = pose.last().pose();
                rect(out,matrix,-1.5f,-1.5f,1.5f,1.5f,0xffffe889);
                rect(out,matrix,-.5f,-4,.5f,4,0xfffffbd7);
                rect(out,matrix,-3,-.5f,3,.5f,0xfffffbd7);
                pose.popPose();
            }
        }
    }

    private static void rect(VertexConsumer out, Matrix4f pose, float x, float y, float x2, float y2, int color) {
        out.addVertex(pose,x,y,0).setColor(color).setLight(LightTexture.FULL_BRIGHT);
        out.addVertex(pose,x,y2,0).setColor(color).setLight(LightTexture.FULL_BRIGHT);
        out.addVertex(pose,x2,y2,0).setColor(color).setLight(LightTexture.FULL_BRIGHT);
        out.addVertex(pose,x2,y,0).setColor(color).setLight(LightTexture.FULL_BRIGHT);
    }
}
