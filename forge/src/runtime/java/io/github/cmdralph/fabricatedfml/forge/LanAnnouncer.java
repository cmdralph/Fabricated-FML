package io.github.cmdralph.fabricatedfml.forge;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

import com.mojang.logging.LogUtils;
import net.minecraftforge.network.DualStackUtils;
import org.slf4j.Logger;

/**
 * Tells the clients of the local network about a dedicated server, as Forge does with a class that it takes from the
 * client into its servers. It ends when it is interrupted.
 */
public final class LanAnnouncer extends Thread {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final int PORT = 4445;
	private static final long PAUSE_MILLIS = 1500;

	private final byte[] message;

	public LanAnnouncer(String description, int port) {
		super("LAN announcer");
		setDaemon(true);
		message = ("[MOTD]" + description + "[/MOTD][AD]" + port + "[/AD]").getBytes(StandardCharsets.UTF_8);
	}

	@Override
	public void run() {
		try (DatagramSocket socket = new DatagramSocket()) {
			InetAddress group = InetAddress.getByName(DualStackUtils.getMulticastGroup());
			while (true) {
				socket.send(new DatagramPacket(message, message.length, group, PORT));
				Thread.sleep(PAUSE_MILLIS);
			}
		} catch (IOException e) {
			LOGGER.warn("Not telling the local network about this server: {}", e.toString());
		} catch (InterruptedException e) {
			// The server stops.
		}
	}
}
