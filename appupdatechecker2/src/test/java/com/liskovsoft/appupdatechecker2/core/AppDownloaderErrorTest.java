package com.liskovsoft.appupdatechecker2.core;

import android.app.Application;
import android.net.Uri;
import android.os.Looper;

import com.liskovsoft.appupdatechecker2.other.downloadmanager.DownloadManager.HttpException;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * NEWTUBE(update-errors): a failed update download used to reach the listener as "Install path is
 * null", whatever had gone wrong.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AppDownloaderErrorTest {
    private static final int MIN_APK_BYTES = 1_000;
    private static final long TIMEOUT_MS = 20_000;

    private ServerSocket mServer;
    private String mPath;
    private Exception mError;

    @Before
    public void setUp() throws IOException {
        mServer = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
    }

    @After
    public void tearDown() throws IOException {
        mServer.close();
    }

    @Test
    public void anHttpErrorReportsItsCode() throws Exception {
        // Longer than the smallest APK: the size check alone let such a page through
        serve("403 Forbidden", 5_000, 5_000);

        download();

        assertEquals(403, ((HttpException) mError.getCause()).code);
        assertNoFileLeft();
    }

    @Test
    public void aDroppedTransferKeepsTheNetworkError() throws Exception {
        serve("200 OK", 50_000, 5_000);

        download();

        assertTrue("cause=" + mError.getCause(), mError.getCause().getCause() instanceof IOException);
        assertNoFileLeft();
    }

    @Test
    public void aClosedServerKeepsTheNetworkError() throws Exception {
        mServer.close();

        download();

        assertTrue("cause=" + mError.getCause(), mError.getCause().getCause() instanceof IOException);
    }

    @Test
    public void aFileTooSmallForAnApkIsInvalid() throws Exception {
        serve("200 OK", 100, 100);

        download();

        assertTrue("cause=" + mError.getCause(), mError.getCause() instanceof InvalidApkException);
        assertNoFileLeft();
    }

    @Test
    public void aCompleteDownloadReportsNoError() throws Exception {
        serve("200 OK", 5_000, 5_000);

        download();

        assertNull(mError);
        assertEquals(5_000, new File(mPath).length());
    }

    private void download() throws InterruptedException {
        AppDownloader downloader = new AppDownloader(RuntimeEnvironment.getApplication(), new AppDownloaderListener() {
            @Override
            public void onApkDownloaded(String path) {
                mPath = path;
            }

            @Override
            public void onDownloadError(Exception e) {
                mError = e;
            }
        }, MIN_APK_BYTES);

        downloader.download(new Uri[] {Uri.parse("http://127.0.0.1:" + mServer.getLocalPort() + "/update.apk")});

        long deadlineMs = System.currentTimeMillis() + TIMEOUT_MS;
        while (mPath == null && mError == null && System.currentTimeMillis() < deadlineMs) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }

        assertTrue("the download never answered", mPath != null || mError != null);
        if (mError != null) {
            assertNotNull("no cause: " + mError, mError.getCause());
        }
    }

    private void assertNoFileLeft() {
        assertFalse(new File(RuntimeEnvironment.getApplication().getCacheDir(), "update.apk").exists());
    }

    /** Answers every request with {@code length} promised bytes, of which only {@code sent} arrive. */
    private void serve(String status, int length, int sent) {
        Thread thread = new Thread(() -> {
            while (!mServer.isClosed()) {
                try (Socket socket = mServer.accept()) {
                    readRequest(socket.getInputStream());
                    socket.getOutputStream().write(("HTTP/1.1 " + status + "\r\nContent-Length: " + length
                            + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().write(new byte[sent]);
                    socket.getOutputStream().flush();
                } catch (IOException e) {
                    // the server was closed, or the client left first
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    private static void readRequest(InputStream in) throws IOException {
        int newlines = 0;
        int b;
        while (newlines < 2 && (b = in.read()) != -1) {
            if (b == '\n') {
                newlines++;
            } else if (b != '\r') {
                newlines = 0;
            }
        }
    }
}
