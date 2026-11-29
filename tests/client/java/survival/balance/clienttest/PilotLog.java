package survival.balance.clienttest;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;

final class PilotLog {
    private final Path path;
    private long dropped;

    PilotLog(Path path) { this.path=path; }

    void append(Map<String,Object> row, Gson json) {
        if (dropped>0) row.put("droppedRowsSinceLastWrite",dropped);
        try {
            Files.writeString(path,json.toJson(row)+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            if (dropped>0) System.err.println("BBPILOT_LOG_RECOVERED dropped="+dropped+" file="+path);
            dropped=0;
        } catch (IOException failure) {
            dropped++;
            if (dropped==1 || dropped%100==0)
                System.err.println("BBPILOT_LOG_ERROR dropped="+dropped+" file="+path+" "+failure);
        }
    }
}
