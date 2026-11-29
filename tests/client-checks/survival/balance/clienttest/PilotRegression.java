package survival.balance.clienttest;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public final class PilotRegression {
    public static void main(String[] args) throws Exception {
        PilotControls controls=new PilotControls();
        int[] releases={0};
        Runnable release=()->releases[0]++;
        controls.release(release);
        require(releases[0]==0,"inactive pilot altered manual controls");
        controls.take();controls.take();
        controls.release(release);controls.release(release);
        require(releases[0]==1,"pilot failed to release keys once on handoff");
        controls.take();controls.release(release);
        require(releases[0]==2,"pilot failed to release a newly acquired key");

        Path directory=Files.createTempDirectory("boss-pilot-check");
        Path file=directory.resolve("events.jsonl");
        try {
            // A directory at the output pathname forces a deterministic write failure.
            Files.createDirectory(file);
            var log=new PilotLog(file);
            Gson gson=new Gson();
            log.append(new LinkedHashMap<>(Map.of("event","blocked")),gson);
            Files.delete(file);
            log.append(new LinkedHashMap<>(Map.of("event","recovered")),gson);
            log.append(new LinkedHashMap<>(Map.of("event","next")),gson);
            var rows=Files.readAllLines(file);
            require(rows.size()==2,"unexpected client row count");
            var recovered=JsonParser.parseString(rows.get(0)).getAsJsonObject();
            require(recovered.get("droppedRowsSinceLastWrite").getAsLong()==1,"missing loss count");
            require(!JsonParser.parseString(rows.get(1)).getAsJsonObject().has("droppedRowsSinceLastWrite"),"stale loss count");
        } finally {
            Files.deleteIfExists(file);Files.deleteIfExists(directory);
        }
        System.out.println("PASS client input ownership and log recovery, six assertions");
    }

    private static void require(boolean ok,String message) {
        if(!ok)throw new AssertionError(message);
    }
}
