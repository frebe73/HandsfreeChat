# HandsfreeChat

Prata med en Signal-grupp via Bluetooth-headsetet, som med en kommunikationsradio.

1. Tryck på headsetets assistentknapp.
2. Vänta på "Kom" och prata.
3. När du tystnar hör du "Uppfattat". Talet görs om till text på telefonen och skickas i Signal. Du hör "Meddelande skickat" när det är klart.

Nya Signal-meddelanden kan läsas upp i hörlurarna. Appen saknar internetbehörighet: taligenkänningen för Signal körs helt på telefonen.

Headsetknappen kan i stället öppna röstläget i **ChatGPT** eller **Claude**. Se [Prata med ChatGPT eller Claude](#prata-med-chatgpt-eller-claude).

## Det här behövs

- Android 12 eller senare och 64-bitars ARM-processor (arm64-v8a)
- [Signal](https://signal.org/)
- Whisper-modellen, som laddas ner separat (cirka 375 MB, se steg 2)
- En svensk röst i Androids talsyntes, för uppläsningen
- En dator, för att packa modellen till en zip-fil

## 1. Installera appen

1. Öppna [senaste versionen](https://github.com/frebe73/HandsfreeChat/releases/latest) på telefonen och ladda ner filen som slutar på `.apk`.
2. Öppna filen. Android frågar om du vill tillåta installation från webbläsaren eller filhanteraren. Godkänn det och tryck på **Installera**.

## 2. Ladda ner och installera Whisper-modellen

Appen använder KB-Whisper small, Kungliga bibliotekets svenska modell, konverterad till sherpa-onnx-format.

### Ladda ner

Ladda ner de här tre filerna till en egen mapp på datorn:

- [kb-whisper-small-encoder.int8.onnx](https://huggingface.co/frictional123/sherpa-onnx-kb-whisper-int8/resolve/9a6d34117d6a3de2babf86378341010186f26797/kb-whisper-small-encoder.int8.onnx) (112 MB)
- [kb-whisper-small-decoder.int8.onnx](https://huggingface.co/frictional123/sherpa-onnx-kb-whisper-int8/resolve/9a6d34117d6a3de2babf86378341010186f26797/kb-whisper-small-decoder.int8.onnx) (262 MB)
- [kb-whisper-small-tokens.txt](https://huggingface.co/frictional123/sherpa-onnx-kb-whisper-int8/resolve/9a6d34117d6a3de2babf86378341010186f26797/kb-whisper-small-tokens.txt) (1 MB)

Byt inte namn på filerna. Appen känner igen dem på slutet av namnet.

### Packa till en zip-fil

- **Windows:** markera de tre filerna, högerklicka och välj **Komprimera till** → **ZIP-fil** (eller **Skicka till** → **Komprimerad mapp**).
- **Mac:** markera de tre filerna, högerklicka och välj **Komprimera**.

<details>
<summary>Ladda ner och packa med PowerShell i stället</summary>

```powershell
$bas = "https://huggingface.co/frictional123/sherpa-onnx-kb-whisper-int8/resolve/9a6d34117d6a3de2babf86378341010186f26797"
$filer = "kb-whisper-small-encoder.int8.onnx", "kb-whisper-small-decoder.int8.onnx", "kb-whisper-small-tokens.txt"
foreach ($fil in $filer) { curl.exe -fL -o $fil "$bas/$fil" }
Compress-Archive -Path $filer -DestinationPath kb-whisper-small.zip
```

</details>

### Importera i appen

1. För över zip-filen till telefonen, till exempel med USB-kabel till mappen **Download**.
2. Öppna HandsfreeChat, tryck på kugghjulet och välj **Behörigheter och modell**.
3. Tryck på **Whisper-modell** och välj zip-filen.
4. Vänta tills raden visar **✓ Klart**. Sedan kan du ta bort zip-filen från telefonen.

Modellen ligger kvar när appen uppdateras, men försvinner om du avinstallerar den.

## 3. Ge behörigheter

På samma sida, **Behörigheter och modell**, ska alla fyra raderna överst visa **✓ Klart**:

| Rad | Gör så här |
| --- | --- |
| Mikrofon | Tryck och godkänn. |
| Whisper-modell | Se steg 2. |
| Skicka i Signal | Slå på HandsfreeChat under Tillgänglighet. Appen använder det för att trycka på Signals skicka-knapp. |
| Läsa upp meddelanden | Ge HandsfreeChat åtkomst till aviseringar. |

**Är ett val grått eller spärrat?** Öppna telefonens **Inställningar → Appar → HandsfreeChat**, tryck på de tre prickarna uppe till höger och välj **Tillåt begränsade inställningar**. Försök sedan igen.

## 4. Koppla headsetknappen och välj chatt

1. Tryck på **Välj app för headsetknappen**, välj HandsfreeChat och sedan **Alltid**. Börjar appen lyssna är den redan vald.
2. Tryck på **Välj digital assistent** och välj HandsfreeChat. Det behövs för att appen ska kunna visa dina Signal-chattar.
3. Gå till startsidan, tryck på **Välj chatt** och välj vem du vill prata med.

Prova med mikrofonknappen på startsidan först, och sedan med headsetet.

## Prata med ChatGPT eller Claude

Öppna inställningarna med kugghjulet och välj app under **Prata med**. Headsetknappen öppnar då den appens eget röstläge, som lyssnar och svarar. Whisper används inte.

- Appen måste vara installerad och du måste vara inloggad i den.
- Claude kräver att HandsfreeChat är digital assistent (se steg 4).
- Det du säger behandlas av den valda appen enligt dess villkor, inte på telefonen.
- Röstläget kan fortsätta lyssna i bakgrunden. Avsluta det i appen när du är klar.
- Är telefonen låst måste den låsas upp innan röstläget öppnas.

## Bra att veta

- **Låst telefon:** du kan prata, men telefonen måste låsas upp innan meddelandet skickas. Under **Inställningar → Håll olåst** finns en genväg till Androids funktion som håller telefonen upplåst när hörlurarna är anslutna.
- **Historik:** startsidan visar meddelanden som appen själv har sett, högst 200 per chatt. De sparas på telefonen även om de är försvinnande i Signal. Ta bort dem med **Rensa historiken**.
- **Signal kan ändras:** Signal har inget eget gränssnitt för att skicka meddelanden från andra appar, så en uppdatering av Signal kan göra att det slutar fungera.
- Appen är fristående och har ingen koppling till Signal.

## Felsökning

| Problem | Lösning |
| --- | --- |
| "Modellen kunde inte importeras" | Kontrollera att zip-filen innehåller alla tre filerna och att de har kvar sina namn. |
| Inga chattar i listan | Välj **Ingen** som digital assistent och sedan HandsfreeChat igen. Saknas bara en grupp, skicka ett meddelande i den från Signal. |
| Meddelandet skickas inte | Kontrollera att **Skicka i Signal** visar ✓ Klart och att telefonen är upplåst. |
| Inget läses upp | Kontrollera att hörlurarna är anslutna, att **Läsa upp meddelanden** visar ✓ Klart och att uppläsningen är på i inställningarna. |

## Bygga själv

Öppna projektet i Android Studio, eller kör `./gradlew assembleDebug` med JDK 17 eller senare.

## Tack till

- [KB-Whisper](https://huggingface.co/KBLab/kb-whisper-small) från KBLab vid Kungliga biblioteket (Apache 2.0)
- [Den konverterade modellen](https://huggingface.co/frictional123/sherpa-onnx-kb-whisper-int8) (Apache 2.0)
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache 2.0) och [Silero VAD](https://github.com/snakers4/silero-vad) (MIT)
