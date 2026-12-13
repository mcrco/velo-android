//! The chat view's stream: what the reader (app/src/main/assets/chat/reader.pl) prints in a hidden
//! terminal on the agent's machine, as bytes, without a pane.
//!
//! A terminal stream starts with a snapshot of its screen and goes on with the program's bytes and
//! Rex's own messages (`DataStream.zig`). Nobody looks at this terminal: the snapshot is measured and
//! thrown away, Rex's messages are dropped, and the rest is the reader's lines. The reader prints
//! nothing before it is told to (`Core.chatFollow`), so no line is ever part of the snapshot.
const std = @import("std");
const json = std.json;
const model = @import("model.zig");
const tab_meta = @import("TabMetadata.zig");
const ds = @import("DataStream.zig");
const sf = @import("StreamFilter.zig");

const Allocator = std.mem.Allocator;

/// The agents whose conversations the reader reads, by the id `TabMetadata.agent` gives them.
pub const Agent = enum {
    claude,
    codex,
    antigravity,

    pub fn parse(id: []const u8) ?Agent {
        return std.meta.stringToEnum(Agent, id);
    }

    /// The reader's name for it.
    pub fn argument(self: Agent) []const u8 {
        return switch (self) {
            .claude => "claude",
            .codex => "codex",
            .antigravity => "agy",
        };
    }
};

/// The hidden terminal's snapshot is an empty screen: a few kilobytes.
const max_snapshot_bytes = 8 * 1024 * 1024;

/// The process of `agent` in a `com.superlogical.terminal.process` result: the one in front, else the
/// nearest above it, since an agent can run a command in front of itself.
pub fn agentPid(result: json.Value, agent: Agent) ?i64 {
    if (pidOf(model.get(result, "foreground"), agent)) |pid| return pid;
    for (model.items(model.get(result, "ancestors"))) |p| if (pidOf(p, agent)) |pid| return pid;
    return pidOf(model.get(result, "child"), agent);
}

fn pidOf(process: ?json.Value, agent: Agent) ?i64 {
    const p = process orelse return null;
    const id = tab_meta.processAgent(p) orelse return null;
    if (!std.mem.eql(u8, id, @tagName(agent))) return null;
    const pid = model.int(model.get(p, "pid")) orelse return null;
    return if (pid > 0) pid else null;
}

/// The session id in the command that a restart of the terminal would run for the process `pid`
/// (`program_resume_records`): the one argument that is a UUID. The command can hold secrets, so
/// nothing else of it is read or kept.
pub fn resumeSession(result: json.Value, pid: i64) ?[]const u8 {
    for (model.items(model.get(result, "records"))) |record| {
        const owner = model.get(record, "owner") orelse continue;
        if (model.int(model.get(owner, "pid")) != pid) continue;
        for (model.items(model.get(record, "command"))) |word| {
            const text = model.str(word) orelse continue;
            if (isUuid(text)) return text;
        }
    }
    return null;
}

fn isUuid(text: []const u8) bool {
    if (text.len != 36) return false;
    for (text, 0..) |c, i| switch (i) {
        8, 13, 18, 23 => if (c != '-') return false,
        else => if (!std.ascii.isDigit(c) and !(c >= 'a' and c <= 'f')) return false,
    };
    return true;
}

pub const Sink = struct {
    ctx: *anyopaque,
    write: *const fn (*anyopaque, []const u8) anyerror!void,
};

/// The reader's lines out of the terminal stream's bytes.
pub const Lines = struct {
    gpa: Allocator,
    sink: Sink,
    filter: sf.StreamFilter,
    snapshot: std.ArrayList(u8) = .empty,
    framing: ds.Framing = .{},
    /// The snapshot is over: from here on the stream is the program's.
    live: bool = false,
    failed: ?anyerror = null,

    pub fn init(gpa: Allocator, nonce: u64, sink: Sink) Lines {
        return .{ .gpa = gpa, .sink = sink, .filter = .init(gpa, nonce) };
    }

    pub fn deinit(self: *Lines) void {
        self.snapshot.deinit(self.gpa);
        self.filter.deinit();
    }

    /// Stream bytes in arrival order, in any chunking.
    pub fn feed(self: *Lines, data: []const u8) !void {
        const sink: sf.Sink = .{ .ctx = self, .bytes = bytes, .message = message };
        if (self.live) {
            self.filter.feed(data, sink);
            return if (self.failed) |err| err;
        }
        try self.snapshot.appendSlice(self.gpa, data);
        if (!try self.framing.complete(self.snapshot.items, max_snapshot_bytes)) return;
        // Where a snapshot of another format ends only Ghostty's decoder could tell.
        if (self.framing.unknown) return error.UnknownSnapshot;
        self.live = true;
        self.filter.feed(self.snapshot.items[self.framing.len(self.snapshot.items)..], sink);
        self.snapshot.clearAndFree(self.gpa);
        if (self.failed) |err| return err;
    }

    fn bytes(ctx: *anyopaque, data: []const u8) void {
        const self: *Lines = @ptrCast(@alignCast(ctx));
        if (self.failed != null) return;
        self.sink.write(self.sink.ctx, data) catch |err| {
            self.failed = err;
        };
    }

    fn message(_: *anyopaque, _: sf.RexMessage) void {}
};

const testing = std.testing;

const Collected = struct {
    bytes: std.ArrayList(u8) = .empty,
    fn write(ctx: *anyopaque, data: []const u8) anyerror!void {
        const self: *Collected = @ptrCast(@alignCast(ctx));
        try self.bytes.appendSlice(testing.allocator, data);
    }
};

/// An envelope, a READY record with a payload and an empty FINISH.
const snapshot_fixture = "GHOSTSNP\x01\x00" ++
    "\x05\x00\x03\x00\x00\x00\x00\x00\x00\x00abc" ++
    "\x06\x00\x00\x00\x00\x00\x00\x00\x00\x00";

test "the reader's lines come out whole, without the snapshot and Rex's messages, in any chunking" {
    const stream = snapshot_fixture ++ "\x1b_rex1;7;{\"type\":\"resize\",\"columns\":80,\"rows\":24}\x1b\\{\"t\":\"open\"}\r\n{\"t\":\"ready\"}\r\n";
    for (1..stream.len + 1) |step| {
        var got: Collected = .{};
        defer got.bytes.deinit(testing.allocator);
        var lines: Lines = .init(testing.allocator, 7, .{ .ctx = &got, .write = Collected.write });
        defer lines.deinit();
        var at: usize = 0;
        while (at < stream.len) : (at += step) try lines.feed(stream[at..@min(at + step, stream.len)]);
        try testing.expect(lines.live);
        try testing.expectEqualStrings("{\"t\":\"open\"}\r\n{\"t\":\"ready\"}\r\n", got.bytes.items);
    }
}

test "a snapshot of a format not known ends the stream instead of passing its bytes on" {
    var got: Collected = .{};
    defer got.bytes.deinit(testing.allocator);
    var lines: Lines = .init(testing.allocator, 7, .{ .ctx = &got, .write = Collected.write });
    defer lines.deinit();
    try testing.expectError(error.UnknownSnapshot, lines.feed("GHOSTSNP\x09\x00whatever"));
    try testing.expectEqual(0, got.bytes.items.len);
}

fn parsed(text: []const u8) !json.Parsed(json.Value) {
    return json.parseFromSlice(json.Value, testing.allocator, text, .{});
}

test "the agent's process is the one in front, or the nearest above a command it runs" {
    const cases = .{
        .{ "{\"foreground\":{\"pid\":5,\"name\":\"2.1.346\",\"argv0\":\"claude\"}}", Agent.claude, 5 },
        .{ "{\"foreground\":{\"pid\":9,\"name\":\"vim\"},\"ancestors\":[{\"pid\":7,\"name\":\"agy\"},{\"pid\":6,\"name\":\"zsh\"}]}", Agent.antigravity, 7 },
        .{ "{\"foreground\":{\"pid\":9,\"name\":\"vim\"},\"child\":{\"pid\":3,\"name\":\"codex\"}}", Agent.codex, 3 },
        // Another agent in front is not the one asked for.
        .{ "{\"foreground\":{\"pid\":5,\"name\":\"codex\"}}", Agent.claude, null },
        .{ "{\"foreground\":null}", Agent.claude, null },
    };
    inline for (cases) |case| {
        const value = try parsed(case[0]);
        defer value.deinit();
        try testing.expectEqual(@as(?i64, case[2]), agentPid(value.value, case[1]));
    }
}

test "the resume record gives the session of its own process, and nothing but a UUID" {
    const id = "62fc7a1d-23ff-4056-bcd0-2e3a8d2d00f8";
    const value = try parsed("{\"records\":[{\"owner\":{\"pid\":4},\"command\":[\"claude\",\"--resume\",\"11111111-2222-3333-4444-555555555555\"]}," ++
        "{\"owner\":{\"pid\":5},\"command\":[\"claude\",\"--token\",\"hunter2\",\"--resume\",\"" ++ id ++ "\"]}]}");
    defer value.deinit();
    try testing.expectEqualStrings(id, resumeSession(value.value, 5).?);
    try testing.expectEqual(null, resumeSession(value.value, 6));
    const none = try parsed("{\"records\":[{\"owner\":{\"pid\":5},\"command\":[\"claude\",\"--token\",\"hunter2\"]}]}");
    defer none.deinit();
    try testing.expectEqual(null, resumeSession(none.value, 5));
}
