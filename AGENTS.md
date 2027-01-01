# Coding-Guidelines für XFVRP

**Leitlinie: Keep it simple und divide and conquer.** Erweiterungen sollen sich in den vorhandenen VRP-/PDP-Ablauf einfügen. Bevor du eine neue Schicht oder Datenstruktur einführst, prüfe, ob ein vorhandener Builder, eine Submethode oder eine bereits geprüfte Information ausreicht.

## Zuständigkeiten und Datenfluss

- **`XFVRP` bleibt der Einstieg.** Hier werden Import und PreCheck angestoßen, der Planungspfad und die Heuristik gewählt, die Optimierer ausgeführt und der Report angefordert. Kein zusätzlicher Wrapper, der denselben Ablauf als zweiten Planungslauf nachbildet.
- **Prüfe an der passenden Grenze.** Import, Identitäten, Preset-Syntax und andere vom Fahrzeuglauf unabhängige Eingaberegeln kommen in den gemeinsamen PreCheck vor die erste Metrikabfrage. Was von einem konkreten Fahrzeug und den verbleibenden Kunden abhängt, erst dort prüfen. Was Fahrzeiten oder eine fertige Lösung erfordert, mit der vorhandenen Auswertung prüfen.
- **Daten wählen keine Algorithmen.** `XFVRPParameter` und geprüfte Presets enthalten Daten, keine Heuristik- oder Builder-Instanzen. Der aufrufende Code wählt den Builder anhand des Problems. Der `InitialSolutionBuilder` wendet zuerst das Preset an und ergänzt danach mit dem Default-Builder die offenen Anteile.
- **Keine parallelen Eingabepfade.** VRP und PDP beziehen ihre Presets über `setPredefinedSolutionString(...)`. Presets einmal prüfen und die geprüften Daten an die zuständigen Builder geben; keine Preset-Objekte durch den klassischen Routing-Callback reichen. Nur benötigte Argumente übergeben, z. B. nicht Modell **und** die darin enthaltenen Parameter.
- **Auswertung und Ausgabe trennen.** `EvaluationService` bewertet die übergebene Lösung; er interpretiert keine Preset-Syntax. Reportdaten erst für die Ausgabe erfassen. Gekoppelte Transferpläne nicht aus Reports rekonstruieren oder tourweise aussortieren.

## Lesbarkeit und Laufzeit

- **Komplexität in die Blätter verlagern.** Auf der oberen Ebene soll der Ablauf lesbar bleiben. Sonderfälle dort kapseln, wo sie fachlich hingehören, etwa die Zeitfensterentscheidung in `checkTimeWindow()` oder die Fahrzeugbindung in der Auswertung bzw. Ausgabe einer konkreten Tour. Keine Abstraktion einziehen, die nur weiterleitet oder Code verdoppelt.
- **Schreibstil:** kurze, eindeutige Namen; `var`, wenn der Typ aus dem Ausdruck hervorgeht; keine neuen ternären Ausdrücke. Englisches Javadoc für neue öffentliche Methoden und englische Erläuterungen für komplexe Helfer. Bestehende fachlich hilfreiche Kommentare erhalten oder gezielt anpassen.
- **Schlichte Datenträger als Records.** Beispielsweise `RoutingDataBag`, geprüfte Presets und kleine Prüfergebnisse. Veränderliche Objekte wie `Solution` und `Context` bleiben Klassen. Keine Daten doppelt halten: Modellknoten und Compartments sind gemeinsam, im Flottenmodell werden Metriken direkt über den Fahrzeugindex aus Arrays geholt.
- **Häufig ausgeführten Code schlank halten.** In Tour- und Suchschleifen keine unnötigen Streams, Map-Lookups, Allokationen oder zusätzlichen Durchläufe. Bereits erhobene Fakten wiederverwenden, z. B. Service- und Transfermerkmale aus demselben `FeasibilityReport`. Nur reale Abhängigkeiten erfordern eine gemeinsame Auswertung; unterschiedliche Fahrzeugtypen allein nicht.
- **Invarianten beim Erzeugen oder Verändern sichern.** Der Fahrzeugtyp gehört unveränderlich an die Startdepot-Kopie der Tour, nicht an das physische Depot. Builder und Variationsoperatoren erhalten diesen Startknoten, statt `Solution.setRoute(...)` bei jedem Aufruf prüfen zu lassen. Ein Typwechsel erzeugt eine neue Tour und bewertet den betroffenen Plan neu.
- **Klassisches Verhalten erhalten.** Eingabeformate, Standardpfade und Zielfunktionen nicht nebenbei ändern. Neue Preset-Syntax ist eine Erweiterung; kopflose Presets behalten ihre Bedeutung. Eine beabsichtigte API- oder Verhaltensänderung kenntlich machen und dokumentieren.

## Tests und Dokumentation

- **Geeignete Fälle als Grey-Box-Tests über `XFVRP`.** Eingaben über die öffentliche API setzen, `executeRoutePlanning()` aufrufen und Report oder Eingabefehler prüfen. Aussagekräftige Ergebnisse absichern, z. B. Tourreihenfolge, Fahrzeugtyp, Mengenbilanz, Ladezeiten oder das Fehlen eines Teilreports bei Ablehnung.
- **Interne Tests nur, wenn die API den Zustand nicht sinnvoll abbildet.** Beispiele sind beschädigte Tour-Arrays, Teilbewertung oder Kopieren und Kompaktieren. Keine Produktionsmethoden oder Überladungen nur für Tests einführen. Hub- und Transferfälle in `HubSpec`, reine PDP-Preset-Fälle in `PDPPresetSpec`, VRP-Preset-Fälle in `VRPPresetSpec` bündeln.
- **Gezielt testen, dann die Suite ausführen.** Mit dem Gradle-Wrapper testen: `./gradlew test` bzw. `.\gradlew.bat test` unter Windows. Für gezielte Tests `--tests` verwenden. Aussagen zu Laufzeitgewinnen mit einem passenden Benchmark belegen.
- **Doku mitführen.** Die [README](README.md#api-reference) beschreibt die öffentliche API mit Beispielen; [TRANSSHIPMENTS.md](TRANSSHIPMENTS.md) beschreibt Architektur, aktuellen Stand und offene Schritte. Implementiertes, Einschränkungen und geplante Erweiterungen klar voneinander trennen.
