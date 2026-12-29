import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:purv/main.dart';

class TestBridge implements PurvBridge {
  final updates = StreamController<Map>.broadcast();
  final calls = <String>[];
  Map<String, Object> lastArgs = {};

  @override
  Stream<Map> get events => updates.stream;

  @override
  Future<String?> send(
    String name, [
    Map<String, Object> args = const {},
  ]) async {
    calls.add(name);
    lastArgs = args;
    return name == 'read' ? 'Local transcript' : null;
  }

  void snapshot({bool busy = false}) {
    updates.add({
      'phase': busy ? 'RECORDING' : 'STOPPED',
      'message': 'Local only',
      'busy': busy,
      'minutes': 15,
      'windows': [5, 10, 15, 30, 60],
      'rows': [
        {'id': 'a', 'title': 'Today', 'seconds': 82},
      ],
    });
  }
}

void main() {
  late TestBridge bridge;
  setUp(() => bridge = TestBridge());
  tearDown(() async => bridge.updates.close());

  Future<void> open(WidgetTester tester, {bool busy = false}) async {
    await tester.pumpWidget(PurvApp(bridge: bridge));
    bridge.snapshot(busy: busy);
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, String text) async {
    final target = find.text(text).last;
    await tester.ensureVisible(target);
    await tester.pumpAndSettle();
    await tester.tap(target);
    await tester.pumpAndSettle();
  }

  testWidgets('retention and explicit capture commands', (tester) async {
    await open(tester);
    expect(find.text('Save last 15 minutes'), findsNothing);
    await tap(tester, '15');
    await tap(tester, '30 minutes');
    expect(bridge.lastArgs['minutes'], 30);
    await tap(tester, 'Start recording');
    bridge.snapshot(busy: true);
    await tester.pumpAndSettle();
    await tap(tester, 'Save last 15 minutes');
    await tap(tester, 'Stop recording');
    expect(bridge.calls, ['select', 'start', 'save', 'stop']);
  });

  testWidgets('reopening an active service never starts or stops it', (
    tester,
  ) async {
    await open(tester, busy: true);
    expect(find.text('Recording'), findsOneWidget);
    expect(find.text('Save last 15 minutes'), findsOneWidget);
    await tester.pumpWidget(const SizedBox());
    expect(bridge.calls, isEmpty);
    await open(tester, busy: true);
    expect(find.text('Stop recording'), findsOneWidget);
    expect(bridge.calls, isEmpty);
  });

  testWidgets('library actions require a confirmed deletion', (tester) async {
    await open(tester);
    await tap(tester, 'Library');
    expect(find.text('1 min 22 sec'), findsOneWidget);
    await tester.tap(find.byIcon(Icons.play_arrow_rounded));
    await tester.pumpAndSettle();
    expect(bridge.calls.last, 'play');
    await tester.tap(find.byTooltip('More'));
    await tester.pumpAndSettle();
    await tap(tester, 'Transcript');
    await tap(tester, 'Read transcript');
    expect(find.text('Local transcript'), findsOneWidget);
    await tap(tester, 'Close');
    await tester.tap(find.byTooltip('More'));
    await tester.pumpAndSettle();
    await tap(tester, 'Delete');
    await tap(tester, 'Cancel');
    expect(bridge.calls, isNot(contains('delete')));
    await tester.tap(find.byTooltip('More'));
    await tester.pumpAndSettle();
    await tap(tester, 'Delete');
    await tap(tester, 'Delete');
    expect(bridge.calls.last, 'delete');
    expect(bridge.lastArgs['id'], 'a');
  });

  testWidgets('search and model import require explicit input', (tester) async {
    await open(tester);
    await tap(tester, 'Library');
    await tester.enterText(find.byType(TextField), 'road');
    await tester.pump();
    expect(bridge.lastArgs['term'], 'road');
    await tap(tester, 'Settings');
    await tap(tester, 'Offline speech models');
    await tap(tester, 'Import downloaded .bin');
    expect(bridge.calls, ['search', 'search', 'import']);
  });

  testWidgets('transcription progress can be cancelled', (tester) async {
    await open(tester);
    bridge.updates.add({
      'transcribing': true,
      'speechStatus': 'Transcribing 42% · 7s',
    });
    await tester.pumpAndSettle();
    await tap(tester, 'Transcribing 42% · 7s · Cancel');
    expect(bridge.calls.last, 'cancel');
    bridge.updates.add({'transcribing': false, 'speechStatus': null});
    await tester.pumpAndSettle();
    expect(find.textContaining('Transcribing'), findsNothing);
  });
}
