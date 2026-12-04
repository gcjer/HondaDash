package com.hondadash.app;

import com.hondadash.app.vendor.carlife.CarLifeLink;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public class CarLifeConnectTest {
    @Test public void discoveryUsesTheFormalCmdConnectionWithoutClosingAProbe() throws Exception {
        int[] ports = {7240,8240,9240,9241,9242,9340,9440};
        List<ServerSocket> servers = new ArrayList<>();
        List<Socket> clients = Collections.synchronizedList(new ArrayList<>());
        ExecutorService executor = Executors.newFixedThreadPool(8);
        CountDownLatch accepted = new CountDownLatch(7);
        CountDownLatch connected = new CountDownLatch(1);
        AtomicInteger commands = new AtomicInteger();
        List<Future<?>> readers = new ArrayList<>();
        CarLifeLink link = new CarLifeLink(new CarLifeLink.Callback() {
            public void onState(String s) { if (s.equals("七个通道全部连通")) connected.countDown(); }
            public void onVideoInit(int w,int h,int f) {}
            public void onVideoFrame(byte[] b,long t) {}
            public void onAudio(boolean t,int id,byte[] b) {}
            public void onClosed(String why) {}
        },768,432,30);
        try {
            for (int port : ports) {
                ServerSocket server = new ServerSocket();
                servers.add(server);
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress("127.0.0.1",port));
                readers.add(executor.submit(() -> {
                    try {
                        Socket socket = server.accept();
                        clients.add(socket);
                        if (port == 7240) commands.incrementAndGet();
                        accepted.countDown();
                        if (port == 7240) {
                            // A probe would arrive then EOF; the real socket must send HU_VERSION.
                            socket.setSoTimeout(3000);
                            assertEquals(0, socket.getInputStream().read());
                        }
                    } catch (Exception e) { throw new RuntimeException(e); }
                }));
            }
            link.setTargets(Arrays.asList("127.0.0.2","127.0.0.1"));
            Future<?> run = executor.submit(() -> link.connect(4000));
            assertTrue(accepted.await(5,TimeUnit.SECONDS));
            assertTrue(connected.await(1,TimeUnit.SECONDS));
            run.get(5,TimeUnit.SECONDS);
            for (Future<?> reader : readers) reader.get(5, TimeUnit.SECONDS);
            assertEquals(1, commands.get());
            Socket cmd = clients.stream().filter(s -> s.getLocalPort() == 7240).findFirst().get();
            assertFalse(cmd.isClosed());
        } finally {
            link.stop();
            for (Socket s : clients) s.close();
            for (ServerSocket s : servers) s.close();
            executor.shutdownNow();
        }
    }
}
