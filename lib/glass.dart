part of 'main.dart';

TextStyle heading(double size) => TextStyle(
  fontSize: size,
  color: Colors.white,
  fontWeight: FontWeight.w600,
  letterSpacing: -size * .035,
);

class Glass extends StatelessWidget {
  const Glass({
    super.key,
    required this.child,
    this.radius = 30,
    this.highlight = false,
  });
  final Widget child;
  final double radius;
  final bool highlight;
  @override
  Widget build(BuildContext context) {
    final edge = BorderRadius.circular(radius);
    return DecoratedBox(
      decoration: BoxDecoration(
        borderRadius: edge,
        gradient: const LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: [
            Colors.white60,
            Colors.white12,
            Colors.white10,
            Colors.white38,
          ],
          stops: [0, .27, .7, 1],
        ),
      ),
      child: Padding(
        padding: const EdgeInsets.all(.85),
        child: ClipRRect(
          borderRadius: edge,
          child: BackdropFilter(
            filter: ImageFilter.blur(sigmaX: 18, sigmaY: 18),
            child: DecoratedBox(
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: Alignment.topLeft,
                  end: Alignment.bottomRight,
                  colors:
                      highlight
                          ? const [
                            Color(0xffffffff),
                            Color(0xffdedede),
                            Color(0xfffcfcfc),
                          ]
                          : const [
                            Color(0xe9343434),
                            Color(0xf2171717),
                            Color(0xef222222),
                          ],
                ),
              ),
              child: child,
            ),
          ),
        ),
      ),
    );
  }
}

class Press extends StatefulWidget {
  const Press(this.child, this.onTap, {super.key, this.label});
  final Widget child;
  final VoidCallback? onTap;
  final String? label;
  @override
  State<Press> createState() => _PressState();
}

class _PressState extends State<Press> {
  bool down = false;
  @override
  Widget build(BuildContext context) => Semantics(
    button: true,
    enabled: widget.onTap != null,
    label: widget.label,
    child: GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: widget.onTap,
      onTapDown:
          widget.onTap == null ? null : (_) => setState(() => down = true),
      onTapUp: (_) => setState(() => down = false),
      onTapCancel: () => setState(() => down = false),
      child: AnimatedScale(
        scale: down ? .95 : 1,
        duration: const Duration(milliseconds: 125),
        child: widget.child,
      ),
    ),
  );
}

class Wave extends StatelessWidget {
  const Wave({super.key});
  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      for (final double height in <double>[9, 20, 29, 15, 23, 10])
        Container(
          margin: const EdgeInsets.symmetric(horizontal: 1.35),
          width: 3.1,
          height: height,
          decoration: BoxDecoration(
            color: Colors.white,
            borderRadius: BorderRadius.circular(3),
          ),
        ),
    ],
  );
}

class Dial extends StatelessWidget {
  const Dial(this.minutes, this.action, {super.key, required this.active});
  final int minutes;
  final VoidCallback? action;
  final bool active;
  @override
  Widget build(BuildContext context) {
    final size = math.min(
      368.0,
      math.min(
        MediaQuery.sizeOf(context).width - 52,
        math.max(230.0, MediaQuery.sizeOf(context).height * .385),
      ),
    );
    return Center(
      child: Press(
        SizedBox.square(
          dimension: size,
          child: Stack(
            fit: StackFit.expand,
            children: [
              const DecoratedBox(
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  gradient: RadialGradient(
                    colors: [
                      Colors.black,
                      Color(0xff070707),
                      Color(0x00111111),
                    ],
                    stops: [0, .6, 1],
                  ),
                ),
              ),
              AnimatedRotation(
                turns: active ? .32 : 0,
                curve: Curves.easeInOutCubic,
                duration: const Duration(milliseconds: 900),
                child: Image.asset(
                  'assets/dial.png',
                  filterQuality: FilterQuality.high,
                  excludeFromSemantics: true,
                ),
              ),
              Center(
                child: SizedBox(
                  width: size * .44,
                  height: size * .46,
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(
                          '$minutes',
                          style: const TextStyle(
                            fontWeight: FontWeight.w300,
                            fontSize: 84,
                            letterSpacing: -4,
                            height: 1.02,
                          ),
                        ),
                        const SizedBox(height: 6),
                        Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            const Text(
                              'MINUTES',
                              style: TextStyle(
                                color: muted,
                                fontSize: 12,
                                fontWeight: FontWeight.w600,
                                letterSpacing: 2.3,
                              ),
                            ),
                            if (action != null)
                              const Icon(
                                Icons.keyboard_arrow_down_rounded,
                                size: 18,
                                color: muted,
                              ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
        action,
        label: 'Keep last $minutes minutes',
      ),
    );
  }
}

class Dock extends StatelessWidget {
  const Dock(this.page, this.onTap, {super.key});
  final int page;
  final ValueChanged<int> onTap;
  @override
  Widget build(BuildContext context) => Glass(
    radius: 40,
    child: Padding(
      padding: const EdgeInsets.all(6),
      child: Row(
        children: [
          for (int i = 0; i < 3; i++)
            Expanded(
              child: Semantics(
                selected: i == page,
                child: Press(
                  AnimatedContainer(
                    duration: const Duration(milliseconds: 220),
                    padding: const EdgeInsets.symmetric(vertical: 8),
                    decoration: BoxDecoration(
                      color: i == page ? Colors.white : Colors.transparent,
                      borderRadius: BorderRadius.circular(34),
                    ),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(
                          [
                            Icons.graphic_eq_rounded,
                            Icons.library_music_outlined,
                            Icons.tune_rounded,
                          ][i],
                          size: 23,
                          color: i == page ? Colors.black : muted,
                        ),
                        const SizedBox(height: 2),
                        Text(
                          ['Capture', 'Library', 'Settings'][i],
                          style: TextStyle(
                            fontWeight: FontWeight.w600,
                            fontSize: 12,
                            color: i == page ? Colors.black : muted,
                          ),
                        ),
                      ],
                    ),
                  ),
                  () => onTap(i),
                ),
              ),
            ),
        ],
      ),
    ),
  );
}
