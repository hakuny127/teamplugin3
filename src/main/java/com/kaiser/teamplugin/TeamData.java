package com.kaiser.teamplugin;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

public class TeamData {
    public static final int DEFAULT_MAX_MEMBERS = 5;
    public static final int MIN_MAX_MEMBERS = 1;
    public static final int MAX_ALLOWED_MEMBERS = 100;

    private final String id;
    private volatile String name;
    private volatile TeamColor color;
    private volatile UUID leader;
    private volatile boolean open;
    private volatile boolean friendlyFireProtected;
    private volatile int maxMembers;
    private final List<UUID> members = new CopyOnWriteArrayList<>();

    public TeamData(String id, String name, TeamColor color, UUID leader, boolean open, boolean friendlyFireProtected, int maxMembers) {
        this.id = id;
        this.name = name;
        this.color = color != null ? color : TeamColor.AQUA;
        this.leader = leader;
        this.open = open;
        this.friendlyFireProtected = friendlyFireProtected;
        this.maxMembers = Math.max(MIN_MAX_MEMBERS, Math.min(MAX_ALLOWED_MEMBERS, maxMembers));
        if (leader != null) {
            this.members.add(leader);
        }
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public TeamColor getColor() {
        return color;
    }

    public void setColor(TeamColor color) {
        this.color = color != null ? color : TeamColor.AQUA;
    }

    public UUID getLeader() {
        return leader;
    }

    public void setLeader(UUID leader) {
        this.leader = leader;
    }

    /**
     * true  = 입장 요청 허용 (요청 보내기 가능, 팀장 수락 필요)
     * false = 초대 전용 (입장 요청 차단, 초대 수락으로만 입장 가능)
     */
    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean open) {
        this.open = open;
    }

    public boolean isFriendlyFireProtected() {
        return friendlyFireProtected;
    }

    public void setFriendlyFireProtected(boolean friendlyFireProtected) {
        this.friendlyFireProtected = friendlyFireProtected;
    }

    public int getMaxMembers() {
        return maxMembers;
    }

    public void setMaxMembers(int maxMembers) {
        this.maxMembers = Math.max(MIN_MAX_MEMBERS, Math.min(MAX_ALLOWED_MEMBERS, maxMembers));
    }

    public boolean isFull() {
        return members.size() >= maxMembers;
    }

    public List<UUID> getMembers() {
        return Collections.unmodifiableList(members);
    }

    public boolean isMember(UUID uuid) {
        return members.contains(uuid);
    }

    public void addMember(UUID uuid) {
        if (!members.contains(uuid)) {
            members.add(uuid);
        }
    }

    public void removeMember(UUID uuid) {
        members.remove(uuid);
    }

    public String getScoreboardTeamName() {
        return "tp_" + id;
    }
}
