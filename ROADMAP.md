# Phosphor roadmap

The original checklist covered motion, lock transitions, interaction, battery controls, app identity and Android layout. These features now have implementations. The next work is to measure them on real devices and refine the results.

| Priority | Work | Evidence to collect |
| --- | --- | --- |
| Device behavior | Exercise apply, cancel, lock pinning, wake, touch and rotation on Pixel and Samsung launchers. | Android and launcher versions, screen destinations and observed transitions. |
| Power and motion | Compare Starfall, Long exposure, Threshold, Solstice and Basalt at 15, 30 and 60 fps. Include Saver, thermal throttling and screen-off periods. | Matched brightness, run length, missed frames, temperature and measured battery use on physical devices. |
| Library durability | Restore a legacy backup and a photo collection across debug, beta and stable installations. | Compare crops, folders and duplicate counts. Check recovery and storage cleanup. |
| Accessibility | Test browsing, comparison and editing with TalkBack, large text, reduced motion and wide windows. | Record any unreachable controls, clipping or unexpected animation. |
| Desktop transfer | Install the playground on Windows and macOS and reopen offline. | Import all five QR images on Android and verify the palette, speed and composition. |

[Validation history](docs/VALIDATION.md) · [Device checklist](docs/ANDROID_COMPATIBILITY.md) · [Contributing](CONTRIBUTING.md)
