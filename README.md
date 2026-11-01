# AirCrack Mobile — Wi-Fi & Network Analyzer

Android aplikace pro diagnostiku vlastní Wi-Fi/LAN sítě a offline analýzu PCAP souborů.

## Funkce první verze
- Informace o připojení Wi-Fi (SSID, BSSID podle oprávnění Androidu, IP, gateway, maska, RSSI, frekvence, link speed).
- Diagnostika dostupnosti hostů v lokální podsíti pomocí omezeného TCP connect checku.
- Ruční rozsah IP adres, limit počtu hostů a timeout.
- Offline import PCAP/PCAPNG souborů a základní metadata paketů.
- Export výsledků do JSON/CSV.
- Žádné skryté skenování, žádné útoky, žádné zachytávání cizího provozu.

## Platformní omezení
Android bez rootu neposkytuje běžné aplikaci univerzální přístup k monitor mode ani libovolný raw packet capture. Aplikace proto analyzuje PCAP soubory, které uživatel vybere, a neposkytuje falešný slib plnohodnotného Wiresharku. Aktivní kontroly jsou omezené na vlastní lokální síť a uživatelem zadaný rozsah.

## Build
GitHub Actions sestaví debug APK při každém pushi do `main`. Release APK vyžaduje stabilní signing keystore a GitHub Actions secrets.

## Oprávnění
Aplikace vyžaduje jen síťový přístup, stav Wi-Fi/lokace podle verze Androidu a výběr souborů přes systémový picker. Nepotřebuje root.
