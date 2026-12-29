import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'dart:ui' show ImageFilter;
import 'dart:math' as math;
part 'glass.dart';

const muted = Color(0xffbcbcc0);
const ink = Color(0xff090909);

void main() => runApp(const PurvApp());

class PurvBridge {
  const PurvBridge();
  static const _commands = MethodChannel('dev.purv/commands');
  static const _events = EventChannel('dev.purv/events');

  Stream<Map> get events => _events.receiveBroadcastStream().cast<Map>();
  Future<String?> send(String name, [Map<String, Object> args = const {}]) =>
      _commands.invokeMethod<String>(name, args);
}

class PurvApp extends StatelessWidget {
  const PurvApp({super.key, this.bridge = const PurvBridge()});
  final PurvBridge bridge;

  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'Purv',
    debugShowCheckedModeBanner: false,
    theme: ThemeData.dark(useMaterial3: true).copyWith(
      scaffoldBackgroundColor: ink,
      colorScheme: const ColorScheme.dark(
        primary: Colors.white,
        onPrimary: Colors.black,
        secondary: Colors.white,
        surface: Color(0xff1b1b1b),
        onSurface: Colors.white,
      ),
      dialogTheme: const DialogThemeData(
        backgroundColor: Color(0xff1b1b1b),
        surfaceTintColor: Colors.transparent,
      ),
      snackBarTheme: const SnackBarThemeData(
        behavior: SnackBarBehavior.floating,
        backgroundColor: Color(0xff343434),
        contentTextStyle: TextStyle(color: Colors.white),
      ),
    ),
    home: Moments(bridge: bridge),
  );
}

class Moments extends StatefulWidget {
  const Moments({super.key, required this.bridge});
  final PurvBridge bridge;
  @override
  State<Moments> createState() => _MomentsState();
}

class _MomentsState extends State<Moments> {
  late final StreamSubscription<Map> subscription;
  final state = <String, dynamic>{};
  String term = '';
  int page = 0;
  final search = TextEditingController();
  void navigate(int index) {
    FocusScope.of(context).unfocus();
    if (index != 1 && term.isNotEmpty) {
      search.clear();
      term = '';
      send('search', {'term': ''});
    }
    setState(() => page = index);
  }

  @override
  void initState() {
    super.initState();
    subscription = widget.bridge.events.listen(
      (event) {
        if (!mounted) return;
        if (event['notice'] != null) {
          notify(event['notice'] as String);
        } else {
          setState(() => state.addAll(event.cast<String, dynamic>()));
        }
      },
      onError: (Object error) {
        if (mounted) notify('Could not connect to the Android service.');
      },
    );
  }

  @override
  void dispose() {
    search.dispose();
    subscription.cancel();
    super.dispose();
  }

  void notify(String message) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> send(String name, [Map<String, Object> args = const {}]) async {
    try {
      final value = await widget.bridge.send(name, args);
      if (!mounted) return;
      if (name == 'read' || name == 'transcribe') {
        await showDialog<void>(
          context: context,
          builder:
              (ctx) => AlertDialog(
                title: const Text('Transcript'),
                content: SingleChildScrollView(
                  child: SelectableText(
                    value == null
                        ? 'No transcript yet.'
                        : value.isEmpty
                        ? 'No speech detected.'
                        : value,
                  ),
                ),
                actions: [
                  TextButton(
                    onPressed: () => Navigator.pop(ctx),
                    child: const Text('Close'),
                  ),
                ],
              ),
        );
      }
    } on PlatformException catch (e) {
      if (!mounted || e.code == 'cancelled') return;
      notify(e.message ?? 'Operation failed.');
      if (e.code == 'model') await modelMenu();
    } on MissingPluginException {
      if (mounted) notify('Run Purv on an Android phone.');
    }
  }

  Future<int?> menu(String title, List<String> options) =>
      showModalBottomSheet<int>(
        context: context,
        backgroundColor: Colors.transparent,
        useSafeArea: true,
        isScrollControlled: true,
        builder:
            (ctx) => SafeArea(
              child: Padding(
                padding: const EdgeInsets.all(12),
                child: Glass(
                  radius: 34,
                  child: SingleChildScrollView(
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        const SizedBox(height: 10),
                        Container(
                          width: 38,
                          height: 4,
                          decoration: BoxDecoration(
                            color: Colors.white38,
                            borderRadius: BorderRadius.circular(10),
                          ),
                        ),
                        Padding(
                          padding: const EdgeInsets.all(20),
                          child: Text(title, style: heading(21)),
                        ),
                        for (var i = 0; i < options.length; i++) ...[
                          const Divider(height: 1, color: Colors.white12),
                          ListTile(
                            contentPadding: const EdgeInsets.symmetric(
                              horizontal: 24,
                            ),
                            title: Text(options[i]),
                            trailing: Icon(
                              options[i] == '${state['minutes']} minutes'
                                  ? Icons.check_rounded
                                  : Icons.chevron_right_rounded,
                            ),
                            onTap: () => Navigator.pop(ctx, i),
                          ),
                        ],
                        const SizedBox(height: 14),
                      ],
                    ),
                  ),
                ),
              ),
            ),
      );

  Future<void> selectWindow() async {
    final values = (state['windows'] as List).cast<int>();
    final i = await menu('Keep the last…', [
      for (final n in values) '$n minutes',
    ]);
    if (mounted && i != null) await send('select', {'minutes': values[i]});
  }

  Future<void> modelMenu() async {
    final i = await menu('Multilingual Whisper', [
      'Download Tiny • 78 MB',
      'Download Base • 148 MB',
      'Import downloaded .bin',
    ]);
    if (!mounted || i == null) return;
    if (i == 2) {
      await send('import');
    } else {
      await send('download', {'model': i == 0 ? 'Tiny' : 'Base'});
    }
  }

  Future<void> transcriptMenu(String id) async {
    final i = await menu('Offline transcript', [
      'Read transcript',
      'Transcribe with Tiny',
      'Transcribe with Base',
      'Download or import model',
      'Cancel transcription',
    ]);
    if (!mounted || i == null) return;
    switch (i) {
      case 0:
        await send('read', {'id': id});
      case 1:
      case 2:
        await send('transcribe', {'id': id, 'model': i == 1 ? 'Tiny' : 'Base'});
      case 3:
        await modelMenu();
      case 4:
        await send('cancel');
    }
  }

  Future<void> delete(String id) async {
    final ok = await showDialog<bool>(
      context: context,
      builder:
          (ctx) => AlertDialog(
            title: const Text('Delete this moment?'),
            content: const Text(
              'Its transcript will also be deleted. Other saves are preserved.',
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: const Text('Cancel'),
              ),
              TextButton(
                onPressed: () => Navigator.pop(ctx, true),
                child: const Text('Delete'),
              ),
            ],
          ),
    );
    if (mounted && ok == true) await send('delete', {'id': id});
  }

  bool get busy => state['busy'] == true;
  bool get recording => busy && state['phase'] == 'RECORDING';
  bool get stopping =>
      busy && (state['phase'] == 'STOPPING' || state['message'] == 'Stopping…');
  bool get ready => state.containsKey('busy');
  int get minutes => state['minutes'] ?? 15;
  List<Map> get rows => (state['rows'] as List?)?.cast<Map>() ?? const [];
  String get status =>
      !ready
          ? 'Connecting'
          : !busy
          ? 'Ready'
          : stopping
          ? 'Stopping'
          : recording
          ? 'Recording'
          : state['phase'] == 'INTERRUPTED'
          ? 'Paused'
          : 'Preparing';

  Widget pill(
    String title,
    IconData icon,
    VoidCallback? tap, {
    bool white = false,
  }) {
    final color =
        tap == null
            ? Colors.grey
            : white
            ? Colors.black
            : Colors.white;
    return Press(
      Glass(
        highlight: white,
        radius: 40,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 17),
          child: Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(icon, color: color, size: 22),
              const SizedBox(width: 10),
              Flexible(
                child: Text(
                  title,
                  style: heading(
                    17,
                  ).copyWith(color: color, letterSpacing: -.25),
                ),
              ),
            ],
          ),
        ),
      ),
      tap,
    );
  }

  Widget header() => Row(
    children: [
      if (page == 0) ...[const Wave(), const SizedBox(width: 10)],
      Expanded(
        child: Text(['Purv', 'Library', 'Settings'][page], style: heading(32)),
      ),
      Press(
        Glass(
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 9),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Icon(
                  recording ? Icons.mic_rounded : Icons.circle,
                  size: recording ? 17 : 8,
                  color: Colors.white,
                ),
                const SizedBox(width: 7),
                Text(
                  status,
                  style: const TextStyle(
                    fontWeight: FontWeight.w500,
                    fontSize: 13,
                  ),
                ),
              ],
            ),
          ),
        ),
        page == 0 ? null : () => navigate(0),
      ),
    ],
  );

  Widget details(String text) => Text(
    text,
    style: const TextStyle(fontSize: 14, color: muted, height: 1.45),
  );
  Widget item(
    IconData icon,
    String title,
    VoidCallback? tap, {
    String? subtitle,
    Widget? end,
  }) => ListTile(
    contentPadding: const EdgeInsets.symmetric(horizontal: 18, vertical: 5),
    leading: Icon(icon, color: Colors.white),
    title: Text(title, style: heading(16)),
    subtitle: subtitle == null ? null : details(subtitle),
    onTap: tap,
    trailing:
        end ??
        (tap == null
            ? null
            : const Icon(Icons.chevron_right_rounded, color: muted)),
  );

  Widget moment(Map row) {
    final id = row['id'] as String;
    final seconds = row['seconds'] as int;
    return Glass(
      radius: 24,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(12, 14, 6, 14),
        child: Row(
          children: [
            Press(
              Glass(
                radius: 24,
                child: const SizedBox.square(
                  dimension: 44,
                  child: Icon(Icons.play_arrow_rounded, size: 28),
                ),
              ),
              () => send('play', {'id': id}),
              label: 'Play',
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(row['title'], style: heading(15)),
                  const SizedBox(height: 3),
                  details('${seconds ~/ 60} min ${seconds % 60} sec'),
                ],
              ),
            ),
            IconButton(
              tooltip: 'More',
              icon: const Icon(Icons.more_horiz_rounded),
              onPressed: () async {
                final i = await menu('Saved moment', ['Transcript', 'Delete']);
                if (!mounted) return;
                if (i == 0) await transcriptMenu(id);
                if (i == 1) await delete(id);
              },
            ),
          ],
        ),
      ),
    );
  }

  List<Widget> capture() {
    final note = state['message'] as String? ?? '';
    return [
      const SizedBox(height: 22),
      Dial(minutes, ready && !busy ? selectWindow : null, active: recording),
      const SizedBox(height: 22),
      if (recording && !stopping) ...[
        pill(
          'Save last $minutes minutes',
          Icons.bookmark_add_outlined,
          () => send('save'),
          white: true,
        ),
        const SizedBox(height: 10),
      ],
      pill(
        busy ? 'Stop recording' : 'Start recording',
        busy ? Icons.stop_rounded : Icons.mic_rounded,
        !ready || stopping ? null : () => send(busy ? 'stop' : 'start'),
        white: !busy,
      ),
      const SizedBox(height: 14),
      Center(
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Icon(Icons.lock_outline_rounded, color: muted, size: 15),
            const SizedBox(width: 6),
            Flexible(
              child: details(
                busy ? 'Stop clears unsaved audio' : 'Encrypted on this device',
              ),
            ),
          ],
        ),
      ),
      if (note.isNotEmpty &&
          note != 'Ready' &&
          !note.startsWith('Rolling window') &&
          !note.startsWith('Starting') &&
          !stopping)
        Padding(
          padding: const EdgeInsets.only(top: 10),
          child: Center(child: details(note)),
        ),
      const SizedBox(height: 24),
      Row(
        children: [
          Expanded(child: Text('Latest moment', style: heading(20))),
          TextButton(
            onPressed: () => navigate(1),
            child: const Text('View all  ›'),
          ),
        ],
      ),
      const SizedBox(height: 4),
      if (rows.isEmpty)
        Glass(
          radius: 24,
          child: item(
            Icons.bookmark_border_rounded,
            'No saved moments',
            null,
            subtitle: 'Tap Save while recording.',
          ),
        )
      else
        moment(rows.first),
    ];
  }

  List<Widget> settings() => [
    const SizedBox(height: 28),
    Glass(
      child: Column(
        children: [
          item(
            Icons.history_rounded,
            'Recording window',
            ready && !busy ? selectWindow : null,
            subtitle: busy ? 'Stop to change the window' : null,
            end: Text('$minutes min'),
          ),
          const Divider(height: 1, indent: 56, color: Colors.white12),
          item(
            Icons.translate_rounded,
            'Offline speech models',
            modelMenu,
            subtitle: 'Whisper Tiny or Base',
          ),
        ],
      ),
    ),
    const SizedBox(height: 32),
    Text('Privacy', style: heading(22)),
    const SizedBox(height: 14),
    Glass(
      child: Column(
        children: [
          item(
            Icons.lock_outline_rounded,
            'Stored locally',
            null,
            subtitle: 'Audio is encrypted. Stopping clears unsaved audio.',
          ),
          item(
            Icons.mic_none_rounded,
            'Background recording',
            null,
            subtitle:
                'Recording continues when locked. Use the Android notification to save or stop.',
          ),
          item(
            Icons.subtitles_outlined,
            'Transcription',
            null,
            subtitle:
                'Only moments you select are transcribed. Model downloads open in your browser.',
          ),
        ],
      ),
    ),
  ];

  @override
  Widget build(BuildContext context) {
    final content =
        page == 0
            ? capture()
            : page == 2
            ? settings()
            : <Widget>[
              const SizedBox(height: 22),
              Glass(
                child: TextField(
                  controller: search,
                  decoration: const InputDecoration(
                    border: InputBorder.none,
                    prefixIcon: Icon(Icons.search_rounded),
                    hintText: 'Search dates and transcripts',
                    contentPadding: EdgeInsets.symmetric(vertical: 18),
                  ),
                  onChanged: (s) {
                    term = s;
                    send('search', {'term': s});
                  },
                ),
              ),
              const SizedBox(height: 24),
              if (rows.isEmpty)
                details(
                  term.isEmpty
                      ? 'Your saved moments will appear here.'
                      : 'No matches.',
                ),
            ];
    return Scaffold(
      body: DecoratedBox(
        decoration: const BoxDecoration(
          gradient: RadialGradient(
            center: Alignment(-.7, -.88),
            radius: 1.25,
            colors: [Color(0xff303030), Color(0xff141414), Colors.black],
            stops: [0, .46, 1],
          ),
        ),
        child: SafeArea(
          child: Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 540),
              child: Stack(
                children: [
                  Positioned.fill(
                    child: ListView.builder(
                      key: ValueKey(page),
                      keyboardDismissBehavior:
                          ScrollViewKeyboardDismissBehavior.onDrag,
                      padding: EdgeInsets.fromLTRB(
                        22,
                        18,
                        22,
                        state['playing'] == true ||
                                state['transcribing'] == true
                            ? 200
                            : 122,
                      ),
                      itemCount:
                          1 + content.length + (page == 1 ? rows.length : 0),
                      itemBuilder: (_, i) {
                        if (i == 0) return header();
                        if (i <= content.length) return content[i - 1];
                        return Padding(
                          padding: const EdgeInsets.only(bottom: 12),
                          child: moment(rows[i - content.length - 1]),
                        );
                      },
                    ),
                  ),
                  if (state['playing'] == true || state['transcribing'] == true)
                    Positioned(
                      left: 20,
                      right: 20,
                      bottom: 96,
                      child:
                          state['playing'] == true &&
                                  state['transcribing'] != true
                              ? pill(
                                'Stop playback',
                                Icons.stop_rounded,
                                () => send('stopPlayback'),
                              )
                              : pill(
                                "${state['speechStatus'] ?? 'Transcribing'} · Cancel",
                                Icons.close_rounded,
                                () => send('cancel'),
                              ),
                    ),
                  if (MediaQuery.viewInsetsOf(context).bottom == 0)
                    Positioned(
                      left: 22,
                      right: 22,
                      bottom: 14,
                      child: Dock(page, navigate),
                    ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
