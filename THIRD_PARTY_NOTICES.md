# Third-Party Notices

This project bundles and/or links the following third-party components.
Their full license texts are kept in the respective `vendor/` directories
and are reproduced here for convenience. This document applies to **both
source and binary (APK) distributions** of deNCM.

---

## 1. ncmdump

- **Location:** `vendor/ncmdump/`
- **Upstream:** https://git.taurusxin.com/taurusxin/ncmdump
- **License:** MIT License
- **Full text:** `vendor/ncmdump/LICENSE.txt`
- **Usage:** NCM container parsing and decryption core. Modified with
  minimal patches (metadata/cover accessors, progress callback, boundary
  hardening). All modifications remain under the upstream MIT license.

```
MIT License

Copyright (c) taurusxin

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

---

## 2. LAME (MP3 encoder)

- **Location:** `vendor/lame-3.100/`
- **Upstream:** https://lame.sourceforge.io/
- **License:** GNU Lesser General Public License v2.0 or later (LGPL-2.0+)
- **Full text:** `vendor/lame-3.100/COPYING`
- **Usage:** MP3 encoding. LAME is **unmodified** and is shipped as a
  **separately and dynamically linked** shared library (`libmp3lame.so`),
  which satisfies the LGPL "mere aggregation" requirements.

LGPL compliance notes for this distribution:

- The LAME source code is included in this repository (`vendor/lame-3.100/`).
- The LAME library is dynamically linked and **can be replaced** by the
  recipient without modifying or recompiling the rest of the application
  (drop-in replacement of `libmp3lame.so`).
- No proprietary modifications have been made to LAME.

```
                  GNU LESSER GENERAL PUBLIC LICENSE
                       Version 2.1, February 1999

 Copyright (C) 1991, 1999 Free Software Foundation, Inc.
 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 Everyone is permitted to copy and distribute verbatim copies
 of this license document, but changing it is not allowed.

[This is the first notice block only. The complete license text is
 available in vendor/lame-3.100/COPYING.]
```

---

## 3. libFLAC

- **Location:** `vendor/flac-1.5.0/`
- **Upstream:** https://xiph.org/flac/
- **License:** BSD-style (Xiph.Org variant); some bundled documentation
  carries FDL/GPL/LGPL licenses for those documents only.
- **Full text:** `vendor/flac-1.5.0/COPYING.Xiph`
- **Usage:** FLAC software decoding and FLAC metadata block reading/writing.
  Statically linked into `libdencm.so`.

```
Copyright (C) 2000-2009  Josh Coalson
Copyright (C) 2011-2025  Xiph.Org Foundation

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions
are met:

- Redistributions of source code must retain the above copyright
  notice, this list of conditions and the following disclaimer.

- Redistributions in binary form must reproduce the above copyright
  notice, this list of conditions and the following disclaimer in the
  documentation and/or other materials provided with the distribution.

- Neither the name of the Xiph.Org Foundation nor the names of its
  contributors may be used to endorse or promote products derived from
  this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE FOUNDATION OR
CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

---

## 4. App icon

The application icon (`app/src/main/res/drawable-nodpi/feebi_icon.png`)
is an original asset provided by the project owner. It is not covered by
the MIT license of this repository; please do not reuse it without the
owner's permission.

---

## 5. Android / AndroidX / Kotlin / Compose

These are used as build-time and runtime dependencies obtained from
Google's Maven / Maven Central and are governed by their own licenses
(typically Apache License 2.0). They are not redistributed in this
repository.
