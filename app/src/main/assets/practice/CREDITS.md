# Pindrop practice photographs

These five fixed photographs are bundled for the explicitly labeled World practice mode. They are not live Mapillary imagery. Files were downloaded as Wikimedia Commons 1,280-pixel thumbnails on 2026-12-02. They were resized by Wikimedia; the app displays them with pan, zoom, and cropping. Their original licenses remain applicable to these image files. The application code is separate from these photograph licenses.

| Bundled file | Work and photographer | License | Source and camera coordinates |
| --- | --- | --- | --- |
| tokyo.jpg | Tokyo Shibuya Scramble Crossing 2018-10-09 — Benh LIEU SONG | [CC BY-SA 2.0](https://creativecommons.org/licenses/by-sa/2.0/) | [Original](https://commons.wikimedia.org/wiki/File:Tokyo_Shibuya_Scramble_Crossing_2018-10-09.jpg), 35.659344, 139.700680 |
| san_francisco.jpg | Lombard Street, San Francisco — Supercarwaar | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) | [Original](https://commons.wikimedia.org/wiki/File:Lombard_Street,_San_Francisco.jpg), 37.802188, -122.417883 |
| amsterdam.jpg | Canal of Amsterdam — Scorpio835 | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) | [Original](https://commons.wikimedia.org/wiki/File:Canal_of_Amsterdam.jpg), 52.360497, 4.888050 |
| paris.jpg | Rue des Archives direction Rue Rambuteau à Paris (juillet 2025) — Florian Pépellin | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) | [Original](https://commons.wikimedia.org/wiki/File:Rue_des_Archives_direction_Rue_Rambuteau_%C3%A0_Paris_(juillet_2025).JPG), 48.858563, 2.355326 |
| cape_town.jpg | 65 Chiappini Street, Cape Town (01) — Moheen Reeyad | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) | [Original](https://commons.wikimedia.org/wiki/File:65_Chiappini_Street,_Cape_Town_(01).jpg), -33.919665, 18.413600 |

Each round result identifies the photographer and links to the original source and applicable license. Sessions longer than five practice rounds repeat the fixed deck.

# Live Mapillary metadata

The data layer requests the current Mapillary Graph images endpoint over HTTPS with an OAuth authorization header and explicit metadata fields. The client access token is never placed in a URL or included in player-facing errors. Locations are read from computed_geometry with a geometry fallback. Images without contributor information or coordinates are skipped. Local results are independently checked against the 50 km great-circle radius after the search.

Implementation references: [Mapillary API](https://www.mapillary.com/developer/api-documentation/) (login required when inspected), [Mapillary's official Python SDK entity implementation](https://github.com/mapillary/mapillary-python-sdk/blob/main/src/mapillary/config/api/entities.py), and [Mapillary's official SDK entity documentation](https://mapillary.github.io/mapillary-python-sdk/docs/mapillary.config.api/mapillary.config.api.entities/). Live flat and spherical searches, contributor/location metadata, and JPEG downloads were validated with the app owner's client access token. No token is included in this source tree.
