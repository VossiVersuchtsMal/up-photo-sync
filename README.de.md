<p align="center"><img src="docs/icon.svg" width="112" alt="App-Symbol von UP"></p>
<h1 align="center">UP</h1>
<p align="center">for PhotoPrism<br><a href="README.md">English</a></p>

UP kopiert die Fotos und Videos von deinem Android-Handy auf deinen eigenen PhotoPrism-Server. Dazwischen steht kein Cloud-Dienst.

**UP ist eine inoffizielle App aus der Community, ohne Verbindung zur PhotoPrism UG.**

**[Neueste Version herunterladen](https://github.com/VossiVersuchtsMal/up-photo-sync/releases/latest)**

<p align="center">
  <img src="docs/upload-de.png" width="220" alt="Upload-Seite, alles ist auf dem Server">
  <img src="docs/problem-dark-de.png" width="220" alt="Upload-Seite im Dunkelmodus, ein Ordner hat ein Problem">
  <img src="docs/settings-de.png" width="220" alt="Einstellungen mit Server und automatischem Upload">
</p>

> Neu hier? Probiere UP zuerst mit einem kleinen Ordner aus und behalte eine eigene Sicherung deiner Fotos.

## Funktionen

- **Nur eine Richtung:** vom Handy zum Server. UP löscht nichts, weder auf dem Handy noch auf dem Server.
- **Du entscheidest, was hochgeladen wird:** Du wählst den Zielordner auf dem Server und die Ordner auf dem Handy. Vor deiner Bestätigung startet nichts.
- **Automatischer Upload** sofort bei neuen Fotos, alle 1 bis 24 Stunden oder täglich zu fester Uhrzeit, auf Wunsch nur im WLAN oder beim Laden
- **Originale bleiben unverändert**, einschließlich GPS-Position und Aufnahmedatum
- **Nichts wird überschrieben:** Ein anderes Foto mit demselben Namen bekommt einen Zusatz
- **Übersicht** über alle Ordner im Sync, bei Problemen mit Grund
- **Serverstatus** auf einen Blick, mit Hinweis bei fehlendem WLAN
- **Vier Farbprofile**, jeweils hell und dunkel; das App-Symbol wechselt mit
- **Deutsch und Englisch**

## Voraussetzungen

- Android 10 oder neuer
- Ein [PhotoPrism](https://www.photoprism.app)-Server, den das Handy erreicht, mit eingeschaltetem WebDAV und nicht im Nur-Lesen-Modus
- Ein Konto, das WebDAV nutzen darf. Empfohlen ist ein App-Passwort: in PhotoPrism unter Einstellungen › Konto › Apps und Geräte. Mit Zwei-Faktor-Anmeldung ist es nötig.

## Installation

1. Öffne auf dem Handy die [neueste Version](https://github.com/VossiVersuchtsMal/up-photo-sync/releases/latest) und lade die `.apk`-Datei herunter.
2. Öffne die Datei. Android fragt einmal, ob dein Browser Apps installieren darf; erlaube es.
3. Gib die Adresse deines Servers ein, melde dich an und wähle den Zielordner und die Ordner auf dem Handy.

Updates installierst du genauso, einfach über die vorhandene App. UP sagt dir, wenn es eins gibt.

## Gut zu wissen

- PhotoPrism nimmt neue Dateien erst nach einer Pause auf, normalerweise nach etwa fünf Minuten.
- Viele Handys beenden Apps im Hintergrund, um Akku zu sparen. Startet der automatische Upload nicht, nimm UP von der Akku-Optimierung aus; auf der Seite „Info“ gibt es dafür einen Knopf.
- Bei einem Server mit selbst signiertem Zertifikat zeigt UP den Fingerabdruck und nutzt es erst nach deiner Bestätigung. Ändert sich das Zertifikat, pausieren die Uploads, bis du das neue bestätigt hast.
- Bei einer `http`-Adresse werden Passwort und Fotos unverschlüsselt übertragen. Nutze das nur im Heimnetz, sonst `https` oder ein VPN.

## Datenschutz

Keine Werbung, kein Tracking. Fotos und Zugangsdaten gehen nur an den Server, den du einträgst. Das Passwort liegt verschlüsselt auf dem Handy. Einmal am Tag fragt UP bei GitHub nach einer neuen Version; das lässt sich auf der Seite „Info“ abschalten.

## Selbst bauen

```bash
git clone https://github.com/VossiVersuchtsMal/up-photo-sync.git
cd up-photo-sync
./gradlew assembleDebug
```

Du brauchst JDK 17 oder 21 und das Android-SDK.

## Probleme und Ideen

Bitte [hier melden](https://github.com/VossiVersuchtsMal/up-photo-sync/issues). Die [Änderungsliste](CHANGELOG.md) (englisch) zeigt, was sich geändert hat.

## Lizenz

UP ist freie Software unter der [GNU General Public License v3.0](LICENSE). PhotoPrism® ist eine eingetragene Marke der PhotoPrism UG.
