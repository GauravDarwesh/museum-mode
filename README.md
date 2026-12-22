# Museum Mode

**Your TV becomes a museum when you're not watching it.**

A free screensaver and home screen for Android TV: 171 paintings, shown in 4K, chosen to suit the hour, the weather and the
season.

![Nine paintings from the collection: Caillebotte, a Pahari Holi scene, Monet, Kano Motonobu, Seurat, Kandinsky, Church, Andrieu and Turner](docs/images/collection.jpg)

From Monet, Turner and Kandinsky to Japanese ink and Indian miniatures.

| | |
|---|---|
| ![Monet, Rocks at Port-Goulphar](docs/images/screensaver-monet.jpg) | ![Kandinsky, Painting with Troika](docs/images/screensaver-kandinsky.jpg) |
| ![The home screen, with Krishna Lifts Mount Govardhan](docs/images/home.jpg) | ![Bellows, Love of Winter](docs/images/screensaver-winter.jpg) |

*Top: some of the collection. Below: screenshots from a real TV, with the place name replaced.*

## What it does

- **Follows the day.** Mist in the morning, bright scenes by day, sunsets in the evening, moonlight at night, timed by the
  real sunrise and sunset where you live. The screensaver also dims and warms after dark.
- **A new exhibition every Monday.** Twelve of them, including *Winter*, *Claude Monet*, *Paris and the Seine*,
  *Venice and Italy*, *American Skies* and *Courts of India*.
- **Knows when it is raining.** Storms and monsoon paintings come out when it rains in your town.
- **Celebrates.** Holi, Ram Navami, Janmashtami, Ganesh Chaturthi, Dussehra, Diwali, Christmas and India's national days
  have their own paintings. Dates are worked out from the sun and moon up to 2035; regional calendars can differ by a day.
- **A mat for each painting.** Always dark, tinted navy, green, olive, brown or wine to suit the picture.
- **Music that matches.** Calm classical radio by day, fading out after sunset. Indian paintings bring Indian classical music.
- **Real 4K.** Most Android TVs draw apps at 1080p and only play *video* at full resolution, so each painting is a still
  video clip.
- **A quiet home screen**, if you want it: the painting, the time, and your apps as plain words.

## Will it work on my TV?

It runs every day on **one** TV: a OnePlus with Android TV 11 and a 4K panel. Android TV and Google TV from Android 8 up
should work, but nobody has tried yet. `setup.sh` and `undo.sh` were written for this release from the steps used on that TV,
and have not been run on a second one. If you try it, please open an issue and say how it went.

It does not work on Samsung, LG, Roku, Fire TV with Vega OS, or Apple TV.

## Set it up

You need a computer on the same Wi-Fi (Mac or Linux), with [`adb`](https://developer.android.com/tools/releases/platform-tools),
Python 3.10+, `curl`, and `ffmpeg` with libx265.

1. **On the TV**, open Settings → Device Preferences → About and press *Build* seven times. Then, in Developer options, turn on
   *USB debugging* (and *Network debugging* if it is there). Find the TV's address under Settings → Network.

2. **Get the code and the app.** Put `museum-mode.apk` from the [Releases page](https://github.com/GauravDarwesh/museum-mode/releases)
   into a folder called `dist`.

   ```sh
   git clone https://github.com/GauravDarwesh/museum-mode && cd museum-mode
   python3 -m venv .venv && . .venv/bin/activate && pip install -r requirements.txt
   cp config.example.json config.json      # then put your own town in it
   ```

3. **Get the paintings and make the clips.** They are not in this repository because they come to about 3 GB.

   ```sh
   python3 art/fetch.py          # add --4k for the sharpest home screen (almost 7 GB of downloads)
   python3 art/render.py
   ```

4. **Install.** The TV asks once whether to allow your computer; choose *Always allow*.

   ```sh
   sh setup.sh 192.168.1.50 --home --now-playing     # your TV's address; leave out the options you don't want
   sh push.sh 192.168.1.50
   ```

The art appears after 10 idle minutes. **Left** and **Right** change the painting, **Back** closes it.

**To undo everything:** `sh undo.sh 192.168.1.50` puts the old settings back and removes the app.

## Make it yours

| To change | Edit |
|---|---|
| Town, units, radio stations, how often paintings change | `config.json`, then run `setup.sh` again |
| Which paintings, and where they come from | `art/list.tsv` |
| Times of day, exhibitions, festivals | `art/collection.py`, then run it to rebuild `art/catalogue.json` |
| How the TV chooses | [`Curator.kt`](tv/android/app/src/main/java/app/anytvart/Curator.kt) |

To build the app yourself (JDK 21 and the Android SDK): `sh scripts/build-apk.sh`. Tests: `cd tv/android && ./gradlew testDebugUnitTest`.

**AirPlay:** with `--now-playing`, songs from an AirPlay receiver appear under the painting. On TVs whose firmware stops apps
from starting by themselves, Museum Mode also wakes [android-airplay-server](https://github.com/jqssun/android-airplay-server) if you have installed it.

## Privacy

No account, no analytics, nothing collected. The TV contacts [Open-Meteo](https://open-meteo.com/) for the weather, sending the
coordinates in your `config.json` (a town centre is plenty), and the radio stations when music plays. `config.json` and
the notes about your TV stay on your computer; git ignores them. Turn debugging off on the TV when you have finished.

## Credits

- **[Any TV Art](https://github.com/Seagey/any-tv-art) by Seagey** (MIT). Museum Mode grew from its Android app. The screensaver
  service, sun and dimming calculations and build setup began there, and it is well worth a look for Samsung Art Mode.
- **Paintings:** [Art Institute of Chicago](https://www.artic.edu/open-access) and
  [Cleveland Museum of Art](https://www.clevelandart.org/open-access), marked public domain or CC0 by the museums, and Raja Ravi
  Varma through [Wikimedia Commons](https://commons.wikimedia.org/).
- **Weather:** Open-Meteo (CC BY 4.0). **Fonts:** Cormorant Garamond and Jost (SIL Open Font License, in `fonts/`).
- **Music:** Radio Swiss Classic and All India Radio. The streams belong to the broadcasters, and this project only links to them.
- Built with the help of [Claude Code](https://claude.com/claude-code).

Not affiliated with any museum, broadcaster or TV maker.

## Licence

MIT. See [LICENSE](LICENSE).
