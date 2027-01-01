package dev.liooil.gtnhwebterminal;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.util.IChatComponent;

import dev.liooil.gtnhwebterminal.AuthService.PlayerSession;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

/**
 * EntityPlayerMP.addChatMessage writes an S02 to its own connection. NetworkManager schedules these
 * writes in FIFO order on that connection's event loop. Bracket only the synchronous command writes,
 * forwarding every packet unchanged. Never wait for Netty from a server tick.
 */
final class CommandFeedback extends ChannelOutboundHandlerAdapter {
    private final Channel channel;
    private final PlayerSession session;
    private final List<S02PacketChat> packets = new ArrayList<>();
    private final long start = System.nanoTime();
    private int count;
    private boolean ae2List;
    private volatile boolean done;

    CommandFeedback(Channel channel, PlayerSession session) {
        this.channel = channel;
        this.session = session;
        channel.eventLoop().execute(() -> {
            if (channel.isOpen()) channel.pipeline().addLast(this);
        });
    }

    @Override
    public void write(ChannelHandlerContext context, Object packet, ChannelPromise promise) throws Exception {
        if (packet instanceof S02PacketChat && packets.size() < 32) packets.add((S02PacketChat) packet);
        context.write(packet, promise);
    }

    // AE2 rv3-beta-1104 deliberately throws WrongUsageException with Joiner.join(Commands.values()).
    // Only this exact message is informational. Keep any other zero-count response as an error.
    static boolean listReply(boolean confirmedList, String text) {
        return confirmedList && "Chunklogger, Supporters, profile, toggleFullAccess, toggleDebugPaths, toggleDebugTiming".equals(text);
    }

    void finish(int count, boolean ae2List) {
        this.count = count;
        this.ae2List = ae2List;
        channel.eventLoop().execute(() -> {
            try {
                if (channel.pipeline().context(this) != null) channel.pipeline().remove(this);
            } finally {
                done = true;
            }
        });
    }

    boolean publish(ChatService chat) {
        boolean delivered = false;
        if (!done) {
            if (System.nanoTime() - start < 5_000_000_000L) return false;
        } else for (S02PacketChat packet : packets) {
            // The component getter is @SideOnly(CLIENT). Read the public wire representation on either side.
            PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
            try {
                packet.writePacketData(buffer);
                IChatComponent component = IChatComponent.Serializer.func_150699_a(buffer.readStringFromBuffer(32767));
                String text = ChatService.plain(component);
                if (!text.isEmpty()) {
                    chat.reply(session, text, count <= 0 && !listReply(ae2List, text));
                    delivered = true;
                }
            } catch (IOException | RuntimeException | LinkageError ignored) {
                // Malformed/oversized mod output cannot affect delivery to the Minecraft client.
            } finally {
                buffer.release();
            }
        }
        if (!delivered) chat.reply(session, count > 0 ? "命令已处理，无可显示的反馈" : "命令执行失败", count <= 0);
        return true;
    }
}
