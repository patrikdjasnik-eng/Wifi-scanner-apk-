# AirCrack Mobile — Wi-Fi analyzátor pro Android

## Funkce
- Skutečné výsledky Wi-Fi skenu získané přes Android Wi-Fi API.
- SSID, BSSID, RSSI, síla signálu, frekvence, pásmo, kanál, šířka kanálu a bezpečnostní režim.
- Hrubý matematický odhad vzdálenosti z RSSI.
- Český návod přímo v aplikaci.
- Výsledky jsou lokální a neposílají se na server.

## Instalace a první spuštění
1. Nainstaluj APK z GitHub Actions.
2. Zapni Wi-Fi v telefonu.
3. Otevři kartu **Wi-Fi okolí**.
4. Stiskni **Skenovat okolní Wi-Fi**.
5. Povol systémová oprávnění. Android obvykle vyžaduje oprávnění polohy pro seznam okolních sítí; pro tento sken aplikace žádá oprávnění přesné polohy.
6. Počkej na výsledky. Android omezuje četnost skenů, proto při odmítnutí počkej a opakuj později.

## Jak číst výsledky
### RSSI
RSSI je síla přijatého signálu v dBm. Hodnoty jsou záporné; −45 dBm je silnější než −75 dBm. Orientačně: −50 dBm a lepší výborný, −51 až −60 velmi dobrý, −61 až −67 dobrý, −68 až −75 slabší, pod −75 slabý.

### Odhad vzdálenosti
Výpočet je pouze orientační: referenční úroveň −40 dBm ve vzdálenosti 1 m a exponent útlumu 2,7. Skutečný výkon vysílače, antény, zdi, odrazy a rušení způsobují velké odchylky. Není to GPS, triangulace ani lokalizace osob.

### Pásma a kanály
2,4 GHz obvykle lépe prochází překážkami, ale bývá více zarušené. 5 GHz nabízí vyšší kapacitu na kratší vzdálenost. 6 GHz vyžaduje kompatibilní telefon i router. Kanál je odvozen z frekvence hlášené Androidem.

### Zabezpečení
Zobrazuje se bezpečnostní schopnost oznámená přístupovým bodem. WPA3 je preferované, WPA2 běžné, WEP zastaralé a otevřená síť neposkytuje Wi-Fi šifrování. Aplikace neověřuje sílu hesla ani zranitelnost routeru.

## Omezení Androidu
Android omezuje četnost skenování kvůli baterii a soukromí. Výsledky mohou být zastaralé; aplikace proto zobrazuje stáří jednotlivých záznamů a rozlišuje potvrzený nový sken od výsledků z mezipaměti. Skryté SSID se mohou zobrazit bez názvu a dostupná pásma závisejí na telefonu a regionálních pravidlech. Běžná aplikace bez rootu nemá univerzální monitor mode ani neomezený raw packet capture; aplikace proto netvrdí, že je plnohodnotným Wiresharkem nebo Aircrack-ng.

## Bezpečnost
Používej diagnostiku pouze ve vlastní síti nebo se souhlasem jejího provozovatele.