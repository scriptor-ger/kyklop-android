# Third-Party Notices

Kyklop for Android includes the following third-party components.

## Energy Icons

The "robot-vacuum" symbol is used in the following places:

- App icon (`app/src/main/res/drawable-nodpi/ic_launcher_glyph.png`)
- Image `kyklop_blue` in onboarding and setup (tinted)
- Symbol `ic_kyklop_robot` (generated from the symbol `kyklop.robot` of the iOS app, which is
  traced from the original SVG and rotated by 180°)

Source: https://github.com/Sam-r-passmore/energy-icons

```
MIT License

Copyright (c) 2026 Sam Passmore (ItsSam)

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Valetudo

Titles and descriptions of the quirks in
`app/src/main/java/de/moritzclauss/kyklop/optionen/ValetudoQuirkText.kt` and
`app/src/main/res/values*/strings.xml` are taken from Valetudo and translated into German.
The drawing order of the map (`app/src/main/java/de/moritzclauss/kyklop/karte/MapScene.kt`)
follows the Valetudo renderer.

Source: https://github.com/Hypfer/Valetudo

```
Copyright 2018 Sören Beye

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```

The full license text is in [`LICENSE`](LICENSE).

## Material Symbols

The app's symbols (`app/src/main/res/drawable/ic_*.xml`, except `ic_kyklop_robot` and the
`ic_launcher_*` files) come from Google's Material Symbols and are licensed under the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).

Source: https://github.com/google/material-design-icons

## Libraries

The app includes the following libraries, all licensed under the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0):

- Jetpack (AndroidX) – https://developer.android.com/jetpack
- Kotlin, kotlinx.coroutines, kotlinx.serialization – https://kotlinlang.org
- OkHttp – https://square.github.io/okhttp/
