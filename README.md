# MQTT Manager Android

App personale Android per MQTT TCP 1883. Kotlin, Jetpack Compose, Eclipse Paho MQTT v3.

## Funzioni
- Connessione con IP/hostname, porta, username, password e client ID univoco.
- Subscribe multipli, filtri salvati e attivazione/disattivazione.
- Monitor cronologico (ultimi 500 messaggi), QoS e retain.
- Albero gerarchico espandibile costruito dai topic osservati.
- Copia di topic e payload negli appunti; passaggio rapido a Publish e Filtri.
- Publish QoS 0/1/2, retain, conferma prima dell'invio.
- Preset publish salvati localmente, caricabili, inviabili ed eliminabili.
- Riconnessione automatica MQTT (per il monitoraggio mentre l'app è attiva).

## Compilazione GitHub
1. Crea un repository GitHub **privato** chiamato `MQTT-Manager-Android`.
2. Carica **il contenuto** di questo progetto nella radice del repository, inclusa `.github/workflows/android.yml`.
3. Apri **Actions > Compila APK Android > Run workflow**.
4. Alla fine scarica l'artifact `MQTT-Manager-debug-APK`, estrai lo ZIP e installa `app-debug.apk` sul Redmi Note 11S.
5. In app apri **Broker**, inserisci indirizzo, porta 1883, credenziali e premi **Connetti**.

La compilazione avviene su GitHub Actions. Non è incluso un APK già compilato: la build deve riuscire nel tuo repository.

## Limiti e sicurezza
- La porta 1883 senza TLS trasmette credenziali e payload in chiaro. Utilizzare una rete fidata o VPN, senza aprire indiscriminatamente il broker su Internet.
- Host, porta e username sono salvati nelle preferenze locali; la password **non viene salvata**.
- Preset e filtri sono salvati nelle preferenze private dell'app, non nel cloud.
- La lista dei topic non è una discovery MQTT nativa: compaiono solo i topic per cui arrivano messaggi. Il broker deve consentire le subscribe richieste.
- Riconnessione automatica non equivale a un servizio Android permanente in background.
- Versione debug firmata automaticamente da GitHub runner: per aggiornamenti stabili sullo stesso telefono occorre una chiave di firma persistente, da configurare in una successiva release.
- Target SDK 28 è scelto per l'installazione personale e per mantenere un comportamento compatibile con l'app; non è una configurazione per pubblicazione Play Store.
