# Third-party licenses and credits

## Night Route and Lanternlight

Night Route (the default) and Lanternlight are the home-screen tracks. Both compositions are by the Foldcade project, and both are licensed under MIT with this repository. Night Route's chip voices are synthesized by its own script.

The packaged files are `music/nightroute.ogg` and `music/lanternlight.ogg`. The track list, with id, title, composer, license, and file, is `music/tracks/manifest.json`. Both are rendered with MuseScore General 0.2.

## Afterglow

Afterglow is the reference theme in `themes/afterglow`. Its marks, preview, and sounds are original and licensed under MIT. The license text is `themes/afterglow/LICENSE`.

The display face is Nunito Regular (`themes/afterglow/font.ttf`), under the SIL Open Font License. The license text is `themes/afterglow/OFL-Nunito.txt`.

The on-screen controller glyphs, face diamonds, status icons, and platform marks (`mark_*_lit`) are original art under MIT. The generator scripts and shader sources share the MIT license. Those vectors are separate from the painted marks in the theme zip.

## MuseScore General 0.2

Rendered audio is a derivative of MuseScore General. Credit Frank Wen, Michael Cowgill, S. Christian Collins, Ethan Winer, and Michael Schorsch.

The acknowledgements, copyright notices, and MIT permission notice follow in full.

# MuseScore_General.sf2
---

Current version: 0.2  13th May 2020

This is a scaled-down version of **MuseScore_General-HQ.sf2** that replaces some of the larger instruments to save memory and CPU on older PCs. This SoundFont is currently a work-in-progress. Detailed information on presets and sample sources used can be found in "MuseScore_General_Sample_Sources.csv". All instruments without attribution are still using samples from FluidR3Mono.

FluidR3 (original version) by Frank Wen Copyright (c) 2000-02

Mono conversion (FluidR3Mono) by Michael Cowgill Copyright (c) 2014-17

Adaptation for MuseScore_General.sf2 by S. Christian Collins Copyright (c) 2018-19

Temple Blocks instrument provided by Ethan Winer Copyright (c) 2002

Drumline Cymbals provided by Michael Schorsch Copyright (c) 2016

MuseScore_General.sf2 is shared under the MIT license as described in COPYING, as was FluidR3Mono and FluidR3 before it.

The COPYING and README files from the original FluidR3GM file are now displayed here for reference.

The acknowledgements and copyright notices above must be included in any derivative work.


README
---

Fluid (R3) SoundFont

Copyright (c) 2000-2002, 2008 Frank Wen <getfrank@gmail.com>

I hereby release Fluid under the MIT license, as described in COPYING.


Thanks to Toby Smithe for helping to get Fluid included in Ubuntu.

This package, of course, is the original Release 3 of Fluid.  


Fluid was constructed in part from samples found in the public domain that I
edited/cleaned/remixed/programmed and largely from recordings of my own and
in conjunction with the people below who helped along the way:

Suren M. Seron
Scott Hanan
Steve Aupperle
Chris Gillman
Alex Taubr
Chris Prola
Andrew Klenk
Winfried Hubbe 
Dylan
Tim
Gort
Uros Katic 
Ethan Winer (http://www.ethanwiner.com) 


It's obviously been a few years since the project, but its nice to see that
people are still enjoying my work and getting good use out of it.  As always,
I'd like to hear some work done with Fluid so email me, or just email me to
say hello and tell me what is going on in the computer musician world.
Who knows, maybe I'll kick start this project again? ;)


COPYING
---

Mono version:  Copyright (c) 2014-16 Michael Cowgill 
Copyright (c) 2000-2002, 2008 Frank Wen <getfrank@gmail.com>

Permission is hereby granted, free of charge, to any person
obtaining a copy of this software and associated documentation
files (the "Software"), to deal in the Software without
restriction, including without limitation the rights to use,
copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the
Software is furnished to do so, subject to the following
conditions:

The above copyright notice and this permission notice shall be
included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES
OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT
HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR
OTHER DEALINGS IN THE SOFTWARE.


## XZ for Java

`org.tukaani:xz` 1.12 decompresses raw LZMA hunks in PlayStation 2 CHD images for the ARMSX2 plugin. The library is by Lasse Collin and the XZ for Java authors and contributors, with LZMA by Igor Pavlov. It is under the BSD Zero Clause License. Earlier releases of the same library were dedicated to the public domain.

Copyright (c) The XZ for Java authors and contributors

Permission to use, copy, modify, and/or distribute this software for any purpose with or without fee is hereby granted.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.

## zstd-jni and Zstandard

`com.github.luben:zstd-jni` 1.6.0-1 decompresses the blocks of Wii U `.wua` archives for the Fractal plugin, so Foldcade can read a game's title id from its `code/app.xml`. zstd-jni is by Luben Karavelov, under the BSD 2-Clause License. It includes Zstandard 1.6.0 by Meta Platforms, Inc. and affiliates, under the BSD 3-Clause License. Both notices are in [zstd_LICENSE.md](zstd_LICENSE.md). The APK packages that file and shows it on the Licenses screen.
