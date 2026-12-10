package com.automationhub.playwright.browser;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Component
public class BrowserFactory {

    private static final Logger LOG = LoggerFactory.getLogger(BrowserFactory.class);
    private static final Object CREATE_LOCK = new Object();
    private static final List<String> MAC_CHROME = List.of(
            "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
            "/Applications/Google Chrome for Testing.app/Contents/MacOS/Google Chrome for Testing",
            "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"
    );

    public Playwright createPlaywright() {
        synchronized (CREATE_LOCK) {
            return Playwright.create();
        }
    }

    public Browser launchBrowser(
            Playwright playwright,
            boolean headless,
            int slowMo) {

        synchronized (CREATE_LOCK) {
            List<LaunchAttempt> attempts = attempts(headless);
            PlaywrightException last = null;
            for (LaunchAttempt attempt : attempts) {
                try {
                    return playwright.chromium().launch(options(attempt, slowMo));
                } catch (PlaywrightException ex) {
                    last = ex;
                    if (!isLaunchCrash(ex)) {
                        throw wrap(ex, attempt.headless);
                    }
                    LOG.warn("Browser launch crashed ({}). Trying next: {}", shortReason(ex), attempt);
                }
            }
            throw wrap(last, headless);
        }
    }

    static boolean isLaunchCrash(Throwable error) {
        String text = text(error);
        return text.contains("SIGKILL")
                || text.contains("SIGABRT")
                || text.contains("Abort trap")
                || text.contains("TargetClosedError")
                || text.contains("Target page, context or browser has been closed")
                || text.contains("process did exit")
                || text.contains("browser has been closed")
                // Missing channel/binary should fall through to the next attempt (Chrome exe, bundled Chromium, …)
                || text.contains("is not found")
                || text.contains("Executable doesn't exist")
                || text.contains("chromium distribution");
    }

    private List<LaunchAttempt> attempts(boolean headless) {
        List<LaunchAttempt> out = new ArrayList<>();
        // Prefer an installed Chrome binary first — channel lookups often fail when Edge is missing.
        String chrome = firstExisting(MAC_CHROME);
        if (StringUtils.hasText(chrome)) {
            out.add(new LaunchAttempt(null, chrome, headless));
        }
        out.add(new LaunchAttempt("chrome", null, headless));
        String edge = "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge";
        if (Files.isRegularFile(Path.of(edge))) {
            out.add(new LaunchAttempt("msedge", null, headless));
            out.add(new LaunchAttempt(null, edge, headless));
        }
        out.add(new LaunchAttempt(null, null, headless));
        if (!headless) {
            if (StringUtils.hasText(chrome)) {
                out.add(new LaunchAttempt(null, chrome, true));
            }
            out.add(new LaunchAttempt("chrome", null, true));
            out.add(new LaunchAttempt(null, null, true));
        }
        return out;
    }

    private BrowserType.LaunchOptions options(LaunchAttempt attempt, int slowMo) {
        BrowserType.LaunchOptions options = new BrowserType.LaunchOptions()
                .setHeadless(attempt.headless)
                .setSlowMo(Math.max(slowMo, 0))
                // Sandbox + bundled Chromium is frequently SIGKILL'd on macOS; Chrome channel/exe is safer.
                .setChromiumSandbox(false)
                .setArgs(List.of("--disable-dev-shm-usage", "--no-sandbox"));
        if (StringUtils.hasText(attempt.channel)) {
            options.setChannel(attempt.channel);
        }
        if (StringUtils.hasText(attempt.executablePath)) {
            options.setExecutablePath(Path.of(attempt.executablePath));
        }
        return options;
    }

    private String firstExisting(List<String> paths) {
        for (String path : paths) {
            if (Files.isRegularFile(Path.of(path))) {
                return path;
            }
        }
        return "";
    }

    private RuntimeException wrap(PlaywrightException error, boolean headless) {
        String reason = shortReason(error);
        return new IllegalStateException(
                "Playwright could not start a browser (" + reason + "). "
                        + "macOS often SIGKILLs the bundled Chromium. Install Google Chrome and retry. "
                        + (headless
                        ? "Headless was on."
                        : "Headed launch failed — the hub will try Chrome, then headless, automatically."),
                error);
    }

    private String shortReason(Throwable error) {
        String text = text(error);
        if (text.contains("SIGKILL")) {
            return "Chromium SIGKILL";
        }
        if (text.contains("TargetClosed")) {
            return "browser closed";
        }
        String message = error == null ? "unknown" : String.valueOf(error.getMessage());
        return message.length() > 180 ? message.substring(0, 180) : message;
    }

    private static String text(Throwable error) {
        if (error == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        Throwable current = error;
        int depth = 0;
        while (current != null && depth++ < 8) {
            out.append(current.getClass().getName()).append(' ').append(current.getMessage()).append('\n');
            current = current.getCause();
        }
        return out.toString();
    }

    private record LaunchAttempt(String channel, String executablePath, boolean headless) {
        @Override
        public String toString() {
            return "channel=" + channel + " exe=" + executablePath + " headless=" + headless;
        }
    }
}
