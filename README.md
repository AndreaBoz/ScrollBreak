# Scroll Break

Un'app Android che toglie a Instagram le sue superfici a scorrimento infinito, lasciando intatto il resto.

Non blocca Instagram: messaggi, profili e ricerca continuano a funzionare. Blocca il pozzo senza fondo.

## Cosa fa

Tre blocchi, attivabili singolarmente:

| Blocco | Cosa succede |
|---|---|
| **Reel** | Aprendo la scheda Reel vieni riportato alla Home di Instagram |
| **Storie** | Il visualizzatore delle Storie si chiude appena si apre |
| **Feed** | Dopo aver scorso oltre i primi post, la lista torna in cima — senza aggiornare |

Il caso del feed è il più delicato: tornare in cima "spingendo" oltre il bordo farebbe scattare il pull-to-refresh di Instagram, che caricherebbe altri contenuti e vanificherebbe il blocco. L'app salta direttamente alla posizione iniziale, e se la lista non lo supporta risale a piccoli passi fermandosi appena arriva in cima.

## Timer di sblocco

Disattivare un blocco richiede di aspettare un countdown e poi confermare. La durata è configurabile (da 5 secondi a 5 minuti), con una regola asimmetrica:

- **allungare** il timer ha effetto subito;
- **accorciarlo** ha effetto dopo 30 minuti.

Il motivo è che l'accorciamento è la mossa che faresti nel momento di tentazione, ed è proprio allora che il timer deve ancora valere. Ogni nuovo accorciamento fa ripartire l'attesa da 30 minuti, senza mai sommarsi.

## Quando Instagram cambia

Il riconoscimento si basa sui nomi interni delle schermate di Instagram, che cambiano con gli aggiornamenti. L'app se ne accorge e lo dice, invece di smettere di funzionare in silenzio:

- ogni blocco è marcato **"Funzionante"** solo se è stato visto scattare davvero sulla versione di Instagram installata; dopo un aggiornamento torna **"Da verificare"**;
- se il servizio non riesce più a leggere nessun elemento dell'interfaccia, lo segnala come errore certo;
- la schermata **Verifica blocchi** guida un test: apri la schermata da controllare e l'app osserva senza intervenire. Se non la riconosce, propone gli identificatori candidati che ha visto, da attivare con un tocco.

Quest'ultima parte permette di riparare l'app dal telefono, senza computer e senza aggiornamenti. Per distinguere gli elementi propri di una schermata da quelli sempre presenti — barra di navigazione, intestazioni — l'app conta in quante schermate compare ciascun identificatore e scarta i più diffusi: usarli come riconoscitori farebbe scattare il blocco ovunque.

## Privacy

Tutto avviene sul dispositivo. **L'app non dichiara alcun permesso**, nemmeno l'accesso a internet: non può trasmettere nulla, per costruzione. Non registra il contenuto che guardi, solo i nomi tecnici degli elementi dell'interfaccia usati per riconoscere la schermata.

Per funzionare serve il permesso di accessibilità, ed è concesso solo a Instagram: il filtro è applicato dal sistema Android, quindi con qualsiasi altra app l'app non riceve nemmeno gli eventi.

## Lingue

Italiano, inglese, francese, spagnolo, tedesco. Per aggiungerne una servono tre passi, documentati in [`AppLanguage.kt`](app/src/main/java/com/andreabozzali/scrollbreak/AppLanguage.kt).

## Compilare

Serve JDK 17 o superiore e l'SDK Android (platform 35).

```bash
./gradlew installDebug
```

Per una build di release firmata, copia `keystore.properties.example` in `keystore.properties` e riempi i campi con i dati del tuo keystore. Senza quel file il progetto compila comunque: la release esce non firmata invece di fallire.

```bash
./gradlew assembleRelease
```

## Limiti

Instagram non offre API per questo, quindi il riconoscimento si appoggia all'albero di accessibilità e agli identificatori interni dell'app. Sono stati ricavati da ispezioni reali dell'interfaccia e possono cambiare da una versione all'altra: è il motivo per cui esistono la verifica guidata e gli stati "Funzionante"/"Da verificare".

Testato su Android 16. Richiede Android 9 o superiore.

## Licenza

MIT — vedi [LICENSE](LICENSE).
