package org.galplayer.launcher.scan;

import android.net.Uri;
import android.view.MotionEvent;
import org.galplayer.controls.GameControls;
import org.galplayer.launcher.model.EngineType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

class SafReader {
    public List<SafDocument> children(Uri tree, String id) throws IOException {
        try (var entries = Files.list(Path.of(id))) {
            return entries.map(p -> new SafDocument(tree, p.toString(), p.getFileName().toString(),
                    Files.isDirectory(p))).toList();
        }
    }

    public SafDocument child(List<SafDocument> docs, String name, Boolean directory) {
        return docs.stream().filter(d -> d.getName().equalsIgnoreCase(name) && d.getDirectory() == directory)
                .findFirst().orElse(null);
    }

    public byte[] readBytes(SafDocument doc, int size) throws IOException {
        try (var input = Files.newInputStream(Path.of(doc.getId()))) { return input.readNBytes(size); }
    }

    public static String readText$default(SafReader reader, SafDocument doc, int size, int mask, Object unused)
            throws IOException {
        return new String(reader.readBytes(doc, 8192), java.nio.charset.StandardCharsets.UTF_8);
    }
}

public class EntisIntegrationChecks {
    static void engine(Path path, EngineType expected) {
        EngineDetection result = new EngineDetector(new SafReader()).detect(new Uri(), path.toString());
        assert (result == null ? null : result.getEngine()) == expected : path + " " + result;
    }

    public static void main(String[] games) throws Exception {
        Path root = Path.of(EntisIntegrationChecks.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .resolve("fixtures");
        Path system = Files.createDirectories(root.resolve("System"));
        Path csx = system.resolve("Haruka.csx");
        Files.createFile(root.resolve("HARUKA.EXE"));
        Files.writeString(csx, "System.Console.WriteLine(42);");
        engine(root, null);
        Files.writeString(csx, "Entis\032\0\0\0\0\0\0\0\0\0\0Cotopha Image file");
        engine(root, EngineType.ENTISGLS);
        engine(system, null);
        Files.writeString(root.resolve("main.arc"), "MajiroArcV3.000\0");
        engine(root, EngineType.MAJIRO);
        Files.createFile(root.resolve("main.kcs"));
        engine(root, EngineType.CATSYSTEM2);
        Path archive = Files.createDirectories(root.resolve("archive"));
        Files.writeString(archive.resolve("script.noa"), "Entis\032\0\0\0\004\0\002\0\0\0\0");
        engine(archive, EngineType.ENTISGLS);
        for (String name : games) engine(Path.of(name), EngineType.ENTISGLS);

        var button = new GameControls.SecondaryButton();
        var toggles = new AtomicInteger();
        Runnable toggle = toggles::incrementAndGet;
        int mouse = 0x2002;
        assert !button.handle(new MotionEvent(0x1002, 0, 2, 0), toggle);
        assert !button.handle(new MotionEvent(mouse, 0, 1, 0), toggle);
        assert button.handle(new MotionEvent(mouse, 0, 2, 0), toggle);
        assert button.handle(new MotionEvent(mouse, 11, 2, 2), toggle);
        assert button.handle(new MotionEvent(mouse, 12, 0, 2), toggle);
        assert button.handle(new MotionEvent(mouse, 1, 0, 0), toggle);
        assert toggles.get() == 1;
        assert button.handle(new MotionEvent(mouse, 11, 2, 2), toggle);
        assert toggles.get() == 2;
        System.out.println("GLS detector and mouse tests passed, plus " + games.length + " local game roots");
    }
}
