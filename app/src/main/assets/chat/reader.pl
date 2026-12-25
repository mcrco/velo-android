# Reads a coding agent's conversation for Velo's chat view.
#
#   perl -e <this file> -- AGENT PID [SESSION]      AGENT: claude | codex | agy
#
# Velo runs it in a hidden terminal on the machine the agent runs on (native/src/rex/ChatStream.zig).
# It finds the conversation of exactly the process PID, from what that process itself keeps open or
# writes down, and never guesses from the folder: two agents may share one. SESSION, when given, is
# the id Rex holds for resuming the pane's program; it is used only when the process tells nothing.
#
# It prints nothing until it reads a line: what a terminal prints before the phone has its stream
# arrives as a drawn screen, not as bytes. After that, every further line keeps it alive; with none
# for IDLE seconds it ends, so that it does not outlive a phone that went away. It only reads files.
#
# One JSON object per line, ASCII only (a character is never split, and no control byte of a message
# reaches a terminal). A line read from a record the agent dated has "at", that date as ISO 8601:
#   {"t":"open","agent","session"}  a conversation starts here; what was shown before it goes
#   {"t":"cut"}                     earlier messages were left out
#   {"t":"user","u","x","img"}      the person's message; img: how many pictures it had
#   {"t":"text","u","x"}            the agent's reply, in Markdown
#   {"t":"tool","u","n","i"}        a tool call: its name and its input's short fields
#   {"t":"result","u","x","e"}      the result of the call u; e: it failed
#   {"t":"back","u"}                the person took the message u back: it and all after it goes
#   {"t":"note","u","x"}            a line about the conversation itself
#   {"t":"ready"}                   everything so far has been sent
#   {"t":"none","why"}              no conversation: "wait" (not started yet) or "unknown" (cannot tell)
#   {"t":"end"}                     the agent's process has gone
use strict;
use warnings;
use JSON::PP ();

my ($agent, $pid, $resume) = @ARGV;
$resume = '' unless defined $resume;
die "usage\n" unless defined $pid && $agent =~ /\A(?:claude|codex|agy)\z/ && $pid =~ /\A[0-9]+\z/;

my $UUID = qr/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/;
$resume = '' unless $resume =~ /\A$UUID\z/;
my $home = $ENV{HOME} || (getpwuid($<))[7];
# The tests read a conversation and end instead of following it.
my $once = $ENV{VELO_CHAT_ONCE};
my $IDLE = 150;
# How much of a conversation's end is read at first. A transcript can be hundreds of megabytes, most of it never
# shown: pictures, what a tool keeps of its result beside the result, records the agent files for itself. So the end
# that is read is as long as $DECODE of what has to be decoded reaches back (decoding is what takes the time), and
# never more than the last $BACKLOG of the file.
my $DECODE = 3 * 1024 * 1024;
my $BACKLOG = 64 * 1024 * 1024;
# The longest parts sent: of a message, of a tool's input field, of a tool's result.
my ($MAX_TEXT, $MAX_FIELD, $MAX_RESULT) = (200_000, 4_000, 6_000);

my $in = JSON::PP->new->utf8;
my $out = JSON::PP->new->ascii;
$| = 1;

# When the record being read was written, as the agent filed it; none outside a record.
my $when;
my $DATE = qr/\A\d{4}-\d\d-\d\dT\d\d:\d\d(?::\d\d(?:\.\d+)?)?(?:Z|[+-]\d\d:?\d\d)\z/;

sub say_ {
    my ($l) = @_;
    $l->{at} = $when if defined $when;
    print $out->encode($l), "\n";
}

# The date of record $o: Claude Code and Codex file it as timestamp, agy as created_at.
sub dated {
    my ($o) = @_;
    my $d = $o->{timestamp} // $o->{created_at};
    $when = defined $d && !ref $d && $d =~ $DATE ? $d : undef;
}

sub cut {
    my ($s, $n) = @_;
    return '' unless defined $s && !ref $s;
    $s =~ s/\s+\z//;
    return length($s) > $n ? substr($s, 0, $n) . "\x{2026}" : $s;
}

# The string and number fields of a tool's input, each cut short: what a row needs to say.
sub fields {
    my ($h) = @_;
    return {} unless ref $h eq 'HASH';
    my %f;
    for my $k (keys %$h) {
        my $v = $h->{$k};
        next unless defined $v;
        $v = $out->encode($v) if ref $v eq 'HASH' || ref $v eq 'ARRAY';
        $f{$k} = cut("$v", $MAX_FIELD);
    }
    return \%f;
}

sub slurp {
    my ($path) = @_;
    open(my $h, '<', $path) or return undef;
    local $/;
    return scalar <$h>;
}

sub alive { my $ok = kill(0, $pid); return $ok || $!{EPERM} }
use Errno ();

# The files the process PID holds open.
sub open_files {
    my @names;
    if (-d "/proc/$pid/fd") {
        for my $fd (glob("/proc/$pid/fd/*")) {
            my $to = readlink $fd;
            push @names, $to if defined $to;
        }
        return @names;
    }
    my ($lsof) = grep { -x $_ } qw(/usr/sbin/lsof /usr/bin/lsof /sbin/lsof);
    return () unless $lsof;
    open(my $h, '-|', $lsof, '-n', '-P', '-w', '-p', $pid, '-Fn') or return ();
    while (my $l = <$h>) { chomp $l; push @names, substr($l, 1) if $l =~ /\An/ }
    close $h;
    return @names;
}

# ---------------------------------------------------------------- which conversation

# (session, file): the conversation PID shows now. No file: it has none yet. Nothing: cannot tell.
sub find_claude {
    my $config = "$home/.claude";
    my $session = '';
    # Claude Code keeps one small file per process, which names its session and follows /clear and /resume.
    my $own = slurp("$config/sessions/$pid.json");
    if (defined $own) {
        my $o = eval { $in->decode($own) };
        $session = $o->{sessionId} if ref $o eq 'HASH' && ($o->{sessionId} // '') =~ /\A$UUID\z/;
    }
    $session = $resume if $session eq '';
    return () if $session eq '';
    # The id is unique, so the folder, whose naming is Claude Code's own affair, need not be known.
    my ($file) = glob_in("$config/projects", "$session.jsonl");
    return ($session, $file);
}

# The file NAME in a folder directly in DIR.
sub glob_in {
    my ($dir, $name) = @_;
    opendir(my $d, $dir) or return ();
    for my $sub (readdir $d) {
        next if $sub =~ /\A\.\.?\z/;
        return "$dir/$sub/$name" if -f "$dir/$sub/$name";
    }
    return ();
}

# What agy's own log says it shows: ($log, how far it was read, the conversation).
my ($log, $logged, $streamed) = ('', 0, undef);
sub agy_logged {
    my ($f) = @_;
    ($log, $logged, $streamed) = ($f, 0, undef) if $f ne $log || (-s $f // 0) < $logged;
    open(my $l, '<:raw', $f) or return undef;
    seek($l, $logged, 0);
    while (defined(my $line = <$l>)) {
        last unless $line =~ /\n\z/;
        $logged += length $line;
        if ($line =~ /\] Starting conversation update stream for ($UUID)/) { $streamed = $1 }
        elsif ($line =~ /\] Stream goroutine exited for ($UUID)/) { $streamed = undef if defined $streamed && $streamed eq $1 }
    }
    return $streamed;
}

sub find_agy {
    my ($root, $session, $began);
    for my $f (open_files()) {
        # Up to 1.5.22 agy holds the lock of the conversation it shows, and lets it go for another one.
        if ($f =~ m{\A(.*/[^/]+)/presence/($UUID)\.lock\z}) { ($root, $session) = ($1, $2); last }
        # A later one holds none (1.5.30): the log it has open names the conversation.
        ($root, $began) = ($1, $f) if $f =~ m{\A(.*/[^/]+)/log/cli-[^/]*\.log\z};
    }
    return () unless defined $root;
    $session //= agy_logged($began);
    # It has begun none yet.
    return ('', undef) unless defined $session;
    my $logs = "$root/brain/$session/.system_generated/logs";
    # transcript.jsonl has long replies cut short; the full one is the same steps, whole.
    my ($file) = grep { -f $_ } "$logs/transcript_full.jsonl", "$logs/transcript.jsonl";
    return ($session, $file);
}

sub find_codex {
    for my $f (open_files()) {
        return ($1, $f) if $f =~ m{/rollout-[^/]*?($UUID)\.jsonl\z};
    }
    return () if $resume eq '';
    # The rollout's name ends with the session's id; it is filed under the day it began.
    my $root = ($ENV{CODEX_HOME} || "$home/.codex") . '/sessions';
    for my $day (reverse sort glob("$root/*/*/*")) {
        opendir(my $d, $day) or next;
        for my $n (readdir $d) { return ($resume, "$day/$n") if $n =~ /\Arollout-.*\Q$resume\E\.jsonl\z/ }
    }
    return ($resume, undef);
}

sub find_ { return $agent eq 'claude' ? find_claude() : $agent eq 'agy' ? find_agy() : find_codex() }

# ---------------------------------------------------------------- what a line says

my %after;        # claude: the person's message written after each record
my @waiting;      # agy: calls whose result has not come, in order
my $serial = 0;   # ids for records that have none

sub joined {
    my ($c) = @_;
    return $c unless ref $c eq 'ARRAY';
    return join("\n", map { !ref $_ ? $_ : defined $_->{text} ? $_->{text} : '[' . ($_->{type} // '?') . ']' } @$c);
}

# A JSON value, whatever is nested in it.
my $STRING = qr/"(?:[^"\\]++|\\.)*+"/s;
my $VALUE = qr/(?<v>$STRING|\{(?:[^{}\[\]"]++|$STRING|(?&v))*+\}|\[(?:[^{}\[\]"]++|$STRING|(?&v))*+\]|[^,}\]\s]++)/s;

# Whether a line of Claude Code's transcript can say anything here. Most of its attachments and system records are
# notes to the agent itself; only a message typed while it worked and a compaction are shown.
sub claude_speaks {
    return 0 unless $_[0] =~ /"type":"(?:user|assistant|attachment|system)"/;
    return 0 if $_[0] =~ /\A\{[^{}]{0,400}?"type":"attachment"/ && $_[0] !~ /"queued_command"/;
    return 0 if $_[0] =~ /\A\{[^{}]{0,400}?"type":"system"/ && $_[0] !~ /"compact_boundary"/;
    return 1;
}

# Takes out of a line of Claude Code's transcript, in place, what is never sent: a picture's bytes, a thought and its
# signature, and what a tool keeps of its result beside the result itself. So they are not decoded either.
sub claude_lean {
    $_[0] =~ s/"(data|base64|signature)":"[A-Za-z0-9+\/=]{256,}"/"$1":""/g;
    $_[0] =~ s/"type":"thinking","thinking":$STRING/"type":"thinking","thinking":""/g;
    $_[0] =~ s/"toolUseResult":$VALUE/"toolUseResult":0/;
}

# How much of a line has to be decoded: what the budget of the first read counts.
sub weight {
    return length $_[0] unless $agent eq 'claude';
    return 0 unless claude_speaks($_[0]);
    my $l = $_[0];
    claude_lean($l);
    return length $l;
}

sub claude_line {
    my ($l) = @_;
    return unless claude_speaks($l);
    claude_lean($l);
    my $o = eval { $in->decode($l) } or return;
    dated($o);
    return if $o->{isSidechain} || $o->{isMeta};
    my $u = $o->{uuid} // 's' . $serial++;
    my $type = $o->{type} // '';
    if ($type eq 'system') {
        say_({ t => 'note', u => $u, x => 'Conversation compacted' }) if ($o->{subtype} // '') eq 'compact_boundary';
        return;
    }
    if ($type eq 'attachment') {
        # A message typed while the agent worked reaches it this way.
        my $a = $o->{attachment} || {};
        return unless ($a->{type} // '') eq 'queued_command' && ($a->{commandMode} // 'prompt') eq 'prompt';
        my $prompt = $a->{prompt};
        return claude_user($u, joined($prompt), 0) unless ref $prompt eq 'ARRAY';
        # With a picture it is a list like a message's content: the picture is counted, not written out as "[image]".
        my @parts = grep { ref $_ eq 'HASH' } @$prompt;
        my $pictures = grep { ($_->{type} // '') eq 'image' } @parts;
        my $x = join("\n", map { $_->{text} } grep { ($_->{type} // '') eq 'text' && defined $_->{text} } @parts);
        return claude_user($u, $x, $pictures);
    }
    return if $o->{isCompactSummary};
    my $c = ($o->{message} || {})->{content};
    if (!ref $c) {
        return $type eq 'user' ? claude_user($u, $c, 0, $o->{parentUuid}) : say_({ t => 'text', u => $u, x => cut($c, $MAX_TEXT) });
    }
    my ($n, $pictures, @said) = (0, 0);
    for my $p (@$c) {
        next unless ref $p eq 'HASH';
        my $t = $p->{type} // '';
        my $id = $u . '.' . $n++;
        if ($t eq 'text') {
            if ($type eq 'user') { push @said, $p->{text} }
            elsif (($p->{text} // '') =~ /\S/) { say_({ t => 'text', u => $id, x => cut($p->{text}, $MAX_TEXT) }) }
        }
        elsif ($t eq 'image') { $pictures++ }
        elsif ($t eq 'tool_use') { say_({ t => 'tool', u => $p->{id}, n => $p->{name}, i => fields($p->{input}) }) }
        elsif ($t eq 'tool_result') {
            say_({ t => 'result', u => $p->{tool_use_id}, x => cut(joined($p->{content}), $MAX_RESULT), e => $p->{is_error} ? 1 : 0 });
        }
    }
    claude_user($u, join("\n", @said), $pictures, $o->{parentUuid}) if @said || $pictures;
}

# What Claude Code files as the person's message but the person did not write.
my $claude_aside = qr/\A\s*<(?:local-command-(?:stdout|stderr|caveat)|bash-(?:input|stdout|stderr)|system-reminder|task-notification)>/;

sub claude_user {
    my ($u, $x, $pictures, $parent) = @_;
    $x = '' unless defined $x;
    return if $x =~ $claude_aside;
    if ($x =~ m{<command-name>(.*?)</command-name>}s) {
        my $name = $1;
        my ($args) = $x =~ m{<command-args>(.*?)</command-args>}s;
        $x = join(' ', grep { defined $_ && /\S/ } $name, $args);
    }
    return say_({ t => 'note', u => $u, x => 'Interrupted' }) if $x =~ /\A\s*\[Request interrupted/;
    $x =~ s{<system-reminder>.*?</system-reminder>}{}gs;
    return unless $x =~ /\S/ || $pictures;
    # What stands in the text for a picture is said by their number.
    $x =~ s/\[Image #\d+\] ?//g if $pictures;
    $x =~ s/\A\s+//;
    if (defined $parent) {
        # A second message after the same record: the first was taken back (Esc before a reply, /rewind).
        say_({ t => 'back', u => $after{$parent} }) if defined $after{$parent};
        $after{$parent} = $u;
    }
    say_({ t => 'user', u => $u, x => cut($x, $MAX_TEXT), img => $pictures });
}

sub agy_line {
    my ($l) = @_;
    my $o = eval { $in->decode($l) } or return;
    dated($o);
    my $type = $o->{type} // '';
    my $u = 'a' . ($o->{step_index} // 's' . $serial++);
    my $x = $o->{content};
    if ($type eq 'USER_INPUT') {
        $x = $1 if defined $x && $x =~ m{<USER_REQUEST>\s*(.*?)\s*</USER_REQUEST>}s;
        say_({ t => 'user', u => $u, x => cut($x, $MAX_TEXT), img => 0 }) if defined $x && $x =~ /\S/;
    }
    elsif ($type eq 'PLANNER_RESPONSE') {
        # Results that never came belong to the turn before.
        @waiting = ();
        say_({ t => 'text', u => $u, x => cut($x, $MAX_TEXT) }) if defined $x && $x =~ /\S/;
        say_({ t => 'note', u => "$u.e", x => cut($o->{error}, 600) }) if defined $o->{error} && !ref $o->{error};
        my $n = 0;
        for my $c (@{ ref $o->{tool_calls} eq 'ARRAY' ? $o->{tool_calls} : [] }) {
            my $id = "$u.t" . $n++;
            my %args = %{ ref $c->{args} eq 'HASH' ? $c->{args} : {} };
            for my $k (keys %args) {
                # Some versions file each value as JSON inside the string.
                next unless defined $args{$k} && !ref $args{$k} && $args{$k} =~ /\A"/;
                my $v = eval { JSON::PP->new->allow_nonref->decode($args{$k}) };
                $args{$k} = $v if defined $v;
            }
            push @waiting, $id;
            say_({ t => 'tool', u => $id, n => $c->{name}, i => fields(\%args) });
        }
    }
    elsif ($type eq 'GENERIC') {
        my $id = shift @waiting or return;
        $x = '' unless defined $x;
        $x =~ s/^(?:Created|Completed) At:.*\n?//mg;
        $x =~ s/\A\s+//;
        my $bad = ($o->{status} // '') =~ /\A(?:ERROR|CANCELED)\z/ ? 1 : 0;
        $x = $o->{error} if $bad && $x !~ /\S/ && defined $o->{error} && !ref $o->{error};
        say_({ t => 'result', u => $id, x => cut($x, $MAX_RESULT), e => $bad });
    }
    elsif ($type eq 'ERROR_MESSAGE') { say_({ t => 'note', u => $u, x => cut($o->{error} // $x // 'Error', 600) }) }
    elsif ($type eq 'CHECKPOINT') { say_({ t => 'note', u => $u, x => 'Conversation compacted' }) }
}

sub codex_line {
    my ($l) = @_;
    return unless $l =~ /"type":"(?:user_message|agent_message|item_completed|function_call|function_call_output|custom_tool_call|custom_tool_call_output|turn_aborted|context_compacted|web_search_end)"/;
    $l =~ s/data:image\/[a-z]+;base64,[A-Za-z0-9+\/=]{256,}/data:/g;
    my $o = eval { $in->decode($l) } or return;
    dated($o);
    my $p = $o->{payload} || {};
    my $t = $p->{type} // '';
    my $u = $p->{call_id} // $p->{id} // 'c' . $serial++;
    # Codex before 0.149 files a message as user_message or agent_message, later ones as a completed item.
    if ($t eq 'user_message') {
        my $n = @{ $p->{images} || [] } + @{ $p->{local_images} || [] };
        say_({ t => 'user', u => $u, x => cut($p->{message}, $MAX_TEXT), img => $n }) if $n || ($p->{message} // '') =~ /\S/;
    }
    elsif ($t eq 'agent_message') { say_({ t => 'text', u => $u, x => cut($p->{message}, $MAX_TEXT) }) if ($p->{message} // '') =~ /\S/ }
    elsif ($t eq 'item_completed') {
        my $i = $p->{item} || {};
        my $it = $i->{type} // '';
        return unless $it eq 'UserMessage' || $it eq 'AgentMessage';
        my @c = grep { ref $_ eq 'HASH' } @{ ref $i->{content} eq 'ARRAY' ? $i->{content} : [] };
        my $x = join("\n", map { $_->{text} } grep { defined $_->{text} } @c);
        my $n = grep { ($_->{type} // '') =~ /image/i } @c;
        return unless $x =~ /\S/ || $n;
        $u = $i->{id} // $u;
        say_($it eq 'UserMessage' ? { t => 'user', u => $u, x => cut($x, $MAX_TEXT), img => $n } : { t => 'text', u => $u, x => cut($x, $MAX_TEXT) });
    }
    elsif ($t eq 'function_call') {
        my $a = eval { JSON::PP->new->decode($p->{arguments} // '{}') };
        say_({ t => 'tool', u => $u, n => $p->{name}, i => fields($a) });
    }
    elsif ($t eq 'custom_tool_call') { say_({ t => 'tool', u => $u, n => $p->{name}, i => { input => cut($p->{input}, $MAX_FIELD) } }) }
    elsif ($t eq 'function_call_output' || $t eq 'custom_tool_call_output') {
        my $r = $p->{output};
        my $bad = 0;
        if (defined $r && !ref $r && $r =~ /\A\s*\{/) {
            my $d = eval { JSON::PP->new->decode($r) };
            if (ref $d eq 'HASH' && defined $d->{output}) {
                $bad = 1 if ref $d->{metadata} eq 'HASH' && ($d->{metadata}{exit_code} // 0) != 0;
                $r = $d->{output};
            }
        }
        $r = joined($r) if ref $r eq 'ARRAY';
        $r = '' if !defined $r || ref $r;
        $bad = 1 if $r =~ /^(?:Process exited with code|Exit code:) [1-9]/m;
        say_({ t => 'result', u => $u, x => cut($r, $MAX_RESULT), e => $bad });
    }
    elsif ($t eq 'web_search_end') { say_({ t => 'tool', u => $u, n => 'web_search', i => { query => cut($p->{query}, $MAX_FIELD) } }) }
    elsif ($t eq 'turn_aborted') { say_({ t => 'note', u => $u, x => 'Interrupted' }) }
    elsif ($t eq 'context_compacted') { say_({ t => 'note', u => $u, x => 'Conversation compacted' }) }
}

sub line_ {
    my ($l) = @_;
    # One record the reader does not understand must not end the conversation.
    eval { $agent eq 'claude' ? claude_line($l) : $agent eq 'agy' ? agy_line($l) : codex_line($l); 1 };
    $when = undef;
}

# ---------------------------------------------------------------- following it

my ($shown, $path, $h, $at, $rest, $inode) = ('', undef, undef, 0, '', 0);

sub start_ {
    my ($session, $file) = @_;
    close $h if $h;
    ($shown, $path, $h, $at, $rest) = ($session, $file, undef, 0, '');
    @waiting = ();
    %after = ();
    open($h, '<:raw', $file) or do { $h = undef; $path = undef; return };
    $inode = (stat $h)[1];
    my $size = -s $h;
    say_({ t => 'open', agent => $agent, session => $session });
    $at = first_line($h, $size);
    if ($at > 0) {
        seek($h, $at, 0);
        # agy pairs a result with its call by their order, so it starts at a turn.
        while ($agent eq 'agy' && defined(my $line = <$h>)) {
            last if $line =~ /"type":"USER_INPUT"/;
            $at += length $line;
        }
        say_({ t => 'cut' });
    }
    more_();
    say_({ t => 'ready' });
}

# Where the first read of a file $size long begins: the start of the earliest line that the lines after it leave room
# for, counted back from the end by what each has to have decoded (weight). 0 is the whole file.
sub first_line {
    my ($h, $size) = @_;
    my $floor = $size > $BACKLOG ? $size - $BACKLOG : 0;
    my ($pos, $head, $sum, $first) = ($size, '', 0, $size);
    while ($pos > $floor) {
        my $n = $pos - $floor < 1024 * 1024 ? $pos - $floor : 1024 * 1024;
        $pos -= $n;
        seek($h, $pos, 0);
        my $got = read($h, my $chunk, $n);
        return $first unless defined $got && $got == $n;
        $chunk .= $head;
        # What is before the first line end belongs to a line that began earlier, unless this is the file's start.
        my $whole = $pos > 0 ? index($chunk, "\n") + 1 : 0;
        if ($pos > 0 && $whole == 0) { $head = $chunk; next }
        $head = substr($chunk, 0, $whole);
        my $end = length $chunk;
        while ($end > $whole) {
            my $from = $end - 1 > $whole ? rindex($chunk, "\n", $end - 2) + 1 : $whole;
            $from = $whole if $from < $whole;
            $sum += weight(substr($chunk, $from, $end - $from));
            return $first if $sum > $DECODE && $first < $size;
            $first = $pos + $from;
            $end = $from;
        }
    }
    # A line that began before the last $BACKLOG is left out with what is before it.
    return $first;
}

# The lines written since; a line still being written waits for its end.
sub more_ {
    return unless $h;
    seek($h, $at, 0);
    while (read($h, my $chunk, 1024 * 1024)) {
        $at += length $chunk;
        $rest .= $chunk;
        my $end = rindex($rest, "\n");
        next if $end < 0;
        my $whole = substr($rest, 0, $end);
        $rest = substr($rest, $end + 1);
        line_($_) for split /\n/, $whole;
    }
}

# The phone's go-ahead. The terminal must neither echo what the phone writes nor wait for a whole line.
system('stty', 'raw', '-echo') if -t STDIN;
unless ($once) {
    my $bits = '';
    vec($bits, 0, 1) = 1;
    # None comes when the phone went away while this started.
    exit 0 unless select($bits, undef, undef, 60);
    exit 0 unless sysread(STDIN, my $go, 64);
}

my $heard = time;
my $looked = 0;
my $said = '';
while (1) {
    my $now = time;
    # Which conversation it is can change: /clear, /resume. Asking lsof costs more than reading a small file.
    if ($now - $looked >= ($agent eq 'claude' ? 2 : 6) || !$h) {
        $looked = $now;
        if (!$once && !alive()) { more_(); say_({ t => 'end' }); exit 0 }
        my ($session, $file) = find_();
        if (defined $file) {
            my $other = $session ne $shown || !$h || ((stat $file)[1] // 0) != $inode || (-s $file // 0) < $at;
            if ($other) { start_($session, $file); $said = '' }
        }
        elsif (!$h || (defined $session && $session ne $shown)) {
            # A conversation it has begun but not written down yet: nothing of the one before is shown.
            my $why = defined $session ? 'wait' : 'unknown';
            if ($said ne $why) { $said = $why; close $h if $h; ($h, $shown) = (undef, ''); say_({ t => 'none', why => $why }) }
        }
    }
    more_();
    exit 0 if $once;
    my $bits = '';
    vec($bits, 0, 1) = 1;
    if (select($bits, undef, undef, $h ? 0.4 : 1.5)) {
        my $n = sysread(STDIN, my $beat, 256);
        exit 0 unless $n;
        $heard = time;
    }
    exit 0 if time - $heard > $IDLE;
}
