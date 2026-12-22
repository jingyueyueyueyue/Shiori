"""Exercise compiled Shiori detection and secondary-click handling on a desktop JVM."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile
import tomllib

APP = Path(__file__).resolve().parents[2]
JAVA = APP / "scripts/analysis/EntisIntegrationChecks.java"

# Only Android framework boundaries are stubbed. The detector, SafDocument,
# EngineType and GameControls.SecondaryButton come from the Gradle build.
STUBS = {
    "Uri.java": "package android.net; public class Uri {}",
    "MotionEvent.java": """package android.view;
public record MotionEvent(int source, int action, int state, int button) {
    public boolean isFromSource(int requested) { return (source & requested) == requested; }
    public int getActionMasked() { return action; }
    public int getButtonState() { return state; }
    public int getActionButton() { return button; }
}""",
}


def input_harness():
    """Compile production event methods against Android key constants and a recording SDL sink."""
    src = (APP / "engine-entisgls/src/main/java/io/entisgls/launcher/sdl/EntisGameActivity.java").read_text("utf8")
    methods = src[src.index("    private void tapRight()"):src.index("    @Override public boolean dispatchKeyEvent")]
    return """import android.view.KeyEvent;
import android.view.MotionEvent;
import java.util.*;

public class EntisInputChecks {
    static class View { int getWidth(){return 800;} int getHeight(){return 600;} }
    final View mSurface = new View();
    float mouseX=-1, mouseY=-1;
    boolean rightDown;
    boolean ready(){return true;}
    Object controls;
    final EntisInputChecks taps=this, pad=null;
    void releaseAll(){}
    final HashMap<Long,Integer> keys=new HashMap<>();
    static final int PAD=Integer.MIN_VALUE, TAP=PAD+1;
    final List<String> events=new ArrayList<>();
    final List<Runnable> pending=new ArrayList<>();
    void postDelayed(Runnable r,long delay){assert delay>0;pending.add(r);}
    void removeCallbacksAndMessages(Object tag){assert tag==null;pending.clear();}
    void onNativeKeyDown(int key){events.add("D"+key);}
    void onNativeKeyUp(int key){events.add("U"+key);}
    void onNativeMouse(int mask,int action,float x,float y,boolean relative){
        assert x==400 && y==300 && !relative;
        events.add("M"+mask+"/"+action);
    }
    void expect(String... sequence) {
        pending.forEach(Runnable::run);
        pending.clear();
        assert events.equals(Arrays.asList(sequence)):events;
        events.clear();
    }
""" + methods + """
    void test(){
        tapRight(); tapRight(); expect("M2/0","M0/1");
        tapKey(13); expect("D66","U66");
        tapKey(27); expect("D111","U111");
        tapKey(33); expect("D92","U92");
        tapKey(34); expect("D93","U93");
        tapKey(99); expect();
        send(PAD,113,true); send(4,113,true); releaseDevice(4); expect("D113");
        releaseKeys(false); expect(); releaseKeys(true); expect("U113");
        tapKey(13); tapRight(); releaseKeys(true);
        assert pending.isEmpty();
        expect("D66","M2/0","U66","M0/1");
        controls=new Object(); tapKey(27); expect();
        System.out.println("GLS right click, VK keys, owner, focus and interrupted tap tests passed");
    }
    public static void main(String[] args){new EntisInputChecks().test();}
}
"""


def check(jdk, sdk, games=()):
    cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
    version = tomllib.loads((APP / "gradle/libs.versions.toml").read_text("utf8"))["versions"]["kotlin"]
    stdlib = next((cache / "org.jetbrains.kotlin/kotlin-stdlib" / version).glob(f"*/kotlin-stdlib-{version}.jar"))
    classes = [APP / "launcher/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes",
               APP / "engine-performance/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes", stdlib]
    with tempfile.TemporaryDirectory() as folder:
        scratch = Path(folder)
        cp = os.pathsep.join(map(str, [scratch, *classes]))
        harness = scratch / "EntisInputChecks.java"
        harness.write_text(input_harness(), encoding="utf8")
        subprocess.run([jdk / "bin/javac", "-encoding", "UTF-8", "-cp", sdk / "platforms/android-36/android.jar",
                        "-d", scratch, harness], check=True)
        subprocess.run([jdk / "bin/java", "-ea", "-cp", scratch, "EntisInputChecks"], check=True)
        for name, source in STUBS.items():
            (scratch / name).write_text(source, encoding="utf8")
        subprocess.run([jdk / "bin/javac", "-encoding", "UTF-8", "-cp", cp, "-d", scratch,
                        *(scratch / name for name in STUBS), JAVA], check=True)
        subprocess.run([jdk / "bin/java", "-ea", "-cp", cp, "org.galplayer.launcher.scan.EntisIntegrationChecks",
                        *games], check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk", type=Path, default=Path(os.environ.get("JAVA_HOME", ".")))
    parser.add_argument("--sdk", type=Path, default=Path(os.environ.get("ANDROID_HOME", ".")))
    parser.add_argument("games", type=Path, nargs="*", help="optional GLS game roots for read-only header checks")
    args = parser.parse_args()
    check(args.jdk, args.sdk, args.games)
