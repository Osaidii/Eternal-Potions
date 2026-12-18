package osaidii.eternalpotions;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class EternalState extends SavedData {

    public static final int MAX_LOG_ENTRIES = 200;

    public record LogEntry(long timestamp, String message) {
        public static final Codec<LogEntry> CODEC = RecordCodecBuilder.create(i ->
                i.group(
                        Codec.LONG.fieldOf("t").forGetter(LogEntry::timestamp),
                        Codec.STRING.fieldOf("m").forGetter(LogEntry::message)
                ).apply(i, LogEntry::new)
        );
    }

    public final Map<String, UUID> kings;
    public final Map<String, String> kingNames;
    public final List<String> welcomedPlayers;
    public boolean allThronesAnnounced;
    public final List<LogEntry> activityLog;

    public EternalState() {
        this.kings = new HashMap<>();
        this.kingNames = new HashMap<>();
        this.welcomedPlayers = new ArrayList<>();
        this.allThronesAnnounced = false;
        this.activityLog = new ArrayList<>();
    }

    public EternalState(Map<String, UUID> kings,
                        Map<String, String> kingNames,
                        List<String> welcomedPlayers,
                        boolean allThronesAnnounced,
                        List<LogEntry> activityLog) {
        this.kings = new HashMap<>(kings);
        this.kingNames = new HashMap<>(kingNames);
        this.welcomedPlayers = new ArrayList<>(welcomedPlayers);
        this.allThronesAnnounced = allThronesAnnounced;
        this.activityLog = new ArrayList<>(activityLog);
        while (this.activityLog.size() > MAX_LOG_ENTRIES) {
            this.activityLog.remove(0);
        }
    }

    public static final Codec<EternalState> CODEC = RecordCodecBuilder.create(instance ->
            instance.group(
                    Codec.unboundedMap(Codec.STRING, UUIDUtil.CODEC)
                            .fieldOf("kings")
                            .forGetter(state -> state.kings),
                    Codec.unboundedMap(Codec.STRING, Codec.STRING)
                            .fieldOf("kingNames")
                            .forGetter(state -> state.kingNames),
                    Codec.STRING.listOf()
                            .optionalFieldOf("welcomedPlayers", List.of())
                            .forGetter(state -> state.welcomedPlayers),
                    Codec.BOOL.optionalFieldOf("allThronesAnnounced", false)
                            .forGetter(state -> state.allThronesAnnounced),
                    Codec.list(LogEntry.CODEC)
                            .optionalFieldOf("activityLog", List.of())
                            .forGetter(state -> state.activityLog)
            ).apply(instance, EternalState::new)
    );

    public void addLog(String message) {
        activityLog.add(new LogEntry(System.currentTimeMillis(), message));
        while (activityLog.size() > MAX_LOG_ENTRIES) {
            activityLog.remove(0);
        }
        setDirty();
    }

    public boolean isSlotEmpty(String effectId) {
        return !kings.containsKey(effectId);
    }

    public UUID getKing(String effectId) {
        return kings.get(effectId);
    }

    public String getKingName(String effectId) {
        return kingNames.get(effectId);
    }

    public void crownKing(String effectId, UUID playerUuid, String playerName) {
        kings.put(effectId, playerUuid);
        kingNames.put(effectId, playerName);
        setDirty();
    }

    public void removeKing(String effectId) {
        kings.remove(effectId);
        kingNames.remove(effectId);
        setDirty();
    }

    public void updateKingName(String effectId, String newName) {
        if (!kingNames.containsKey(effectId)) return;
        if (newName.equals(kingNames.get(effectId))) return;
        kingNames.put(effectId, newName);
        setDirty();
    }

    public void setAllThronesAnnounced(boolean value) {
        if (this.allThronesAnnounced == value) return;
        this.allThronesAnnounced = value;
        setDirty();
    }

    public boolean hasBeenWelcomed(UUID uuid) {
        return welcomedPlayers.contains(uuid.toString());
    }

    public void markWelcomed(UUID uuid) {
        String id = uuid.toString();
        if (!welcomedPlayers.contains(id)) {
            welcomedPlayers.add(id);
            setDirty();
        }
    }
}
