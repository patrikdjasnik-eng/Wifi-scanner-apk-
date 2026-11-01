# Network Security Toolkit — síťová diagnostika pro Android

## Funkce
- Skutečné výsledky Wi-Fi skenu získané přes Android Wi-Fi API.
- SSID, BSSID, RSSI, síla signálu, frekvence, pásmo, kanál, šířka kanálu a bezpečnostní režim.
- Filtrování okolních přístupových bodů podle pásma 2,4 / 5 / 6 GHz.
- Diagnostika síly signálu, kanálu, šířky kanálu, stáří výsledku a zabezpečení.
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

### Vzdálenost a poloha přístupových bodů
Aplikace nevypočítává vzdálenost z RSSI. Síla signálu sama o sobě neposkytuje spolehlivý údaj o metrech ani fyzické poloze přístupového bodu; výsledek zásadně ovlivňují antény, výkon vysílače, překážky a odrazy.

### Pásma a kanály
2,4 GHz obvykle lépe prochází překážkami, ale bývá více zarušené. 5 GHz nabízí vyšší kapacitu na kratší vzdálenost. 6 GHz vyžaduje kompatibilní telefon i router. Kanál je odvozen z frekvence hlášené Androidem.

### Zabezpečení
Zobrazuje se bezpečnostní schopnost oznámená přístupovým bodem. WPA3 je preferované, WPA2 běžné, WEP zastaralé a otevřená síť neposkytuje Wi-Fi šifrování. Aplikace neověřuje sílu hesla ani zranitelnost routeru.

## Omezení Androidu
Android omezuje četnost skenování kvůli baterii a soukromí. Výsledky mohou být zastaralé; aplikace proto zobrazuje stáří jednotlivých záznamů a rozlišuje potvrzený nový sken od výsledků z mezipaměti. Skryté SSID se mohou zobrazit bez názvu a dostupná pásma závisejí na telefonu a regionálních pravidlech. Běžná aplikace bez rootu nemá univerzální monitor mode ani neomezený raw packet capture; aplikace proto netvrdí, že je plnohodnotným Wiresharkem nebo Aircrack-ng.

## Bezpečnost
Používej diagnostiku pouze ve vlastní síti nebo se souhlasem jejího provozovatele.

## Vlastní IP adresy a ochrana před skenováním sebe sama

Aplikace načítá IP adresy aktivního síťového spojení telefonu z Android Connectivity API a vynechává je z cílového rozsahu LAN skenu. Sken používá aktuální IPv4 podsíť /24 až /30 a zobrazuje výchozí bránu, pokud ji Android poskytne.


## Objevování zařízení v lokální síti

Na kartě **LAN** lze spustit rychlý nebo hluboký profil vícezdrojového discovery aktivní IPv4 podsítě. Aplikace slučuje výsledky podle IPv4 adresy a používá několik nezávislých metod:

- systémový test dostupnosti přes `InetAddress.isReachable()`;
- 36 omezených TCP connect sond běžných služeb;
- rozpoznání aktivního TCP odmítnutí (connection refused), které je indicií dostupnosti hostitele;
- reverzní DNS pro hostname, pokud je PTR záznam dostupný;
- NetBIOS NBSTAT pro jméno Windows zařízení, pokud služba odpoví;
- Android NSD pro mDNS / DNS-SD (například AirPlay, Google Cast, tisk, SSH, SMB, HomeKit a Matter);
- SSDP / UPnP multicast pro síťové brány, multimediální přehrávače a další kompatibilní zařízení.

Sken je omezen na aktivní IPv4 podsíť /24 až /30 a vynechává vlastní IP telefonu. TCP sondy pouze navazují spojení a ihned je zavírají; neposílají aplikační payloady. mDNS a SSDP jsou doplňkové pasivně-odpovědní discovery protokoly v lokální síti. Android multicast lock je držen pouze po dobu discovery a následně uvolněn.

### Důležitá omezení detekce

Android negarantuje, že `InetAddress.isReachable()` provede čistý ICMP Echo Request. TCP connection refused je užitečná indicie, ale může pocházet také z firewallu. mDNS/SSDP funguje pouze pokud zařízení službu oznamuje a síť multicast nepřekáží. Wi-Fi izolace klientů, VLAN, VPN a firewall mohou zařízení skrýt. Výsledek proto není úplný seznam všech klientů routeru.

Běžná aplikace bez rootu nemá univerzální přístup k ARP/neighbour tabulce, MAC adresám ostatních klientů ani seznamu klientů routeru. MAC/OUI výrobce se proto nezobrazuje, pokud ho Android skutečně neposkytne. Inzerovaný název mDNS služby není automaticky hostname ani model zařízení.

### Identifikace zařízení

Klasifikace používá hostname, otevřené TCP porty a oznámené mDNS/UPnP typy služeb. Konkrétní model nebo výrobce se neodvozuje z pouhého čísla portu. Každý výsledek zobrazuje zdroje identifikace a dostupné indicie; heuristické závěry nejsou prezentovány jako ověřená identita. Zařízení připojená pouze přes Bluetooth se v IP skenu nemusí objevit.

Sken používej pouze v síti, kterou vlastníš nebo máš výslovné oprávnění spravovat.

### Profily, inventář a export

- **Rychlý profil:** menší sada běžných TCP portů pro kratší orientační sken.
- **Hluboký profil:** rozšířená sada 36 TCP portů.
- U nalezených zařízení lze uložit vlastní název, poznámku a příznak oblíbeného zařízení. Metadata jsou lokální v privátním úložišti aplikace.
- Seznam lze filtrovat podle IP, hostname, NetBIOS názvu, inzerované služby nebo vlastního názvu a zobrazit pouze favority.
- Export JSON a CSV zahrnuje adresy, dostupné názvy, služby, zdroje identifikace, časy TCP connect a vlastní inventární metadata. Soubory se ukládají do privátní složky aplikace `files/exports/`.
- Historie označí zařízení jako nepozorované až po dvou po sobě jdoucích skenech. Ani pak to není důkaz, že je zařízení vypnuté.
- Přehled topologie je logické seskupení hostů podle klasifikace, nikoli fyzická mapa sítě.

### MAC/OUI omezení

Android běžné aplikaci neposkytuje univerzální seznam MAC adres ostatních Wi-Fi klientů. Offline OUI databáze proto zatím není připojena k inventáři: bez skutečné MAC adresy by výrobce nebylo možné určit a aplikace ho nesmí odhadovat.



## Ethical World Markdown Vault

Po dokončení každého LAN skenu aplikace automaticky vytvoří český Markdown report v privátním úložišti aplikace: `ethical-world-vault/Skeny/`. Index historie je v `ethical-world-vault/INDEX.md`. Report obsahuje rozsah, datum, počet prověřených adres, seznam zařízení, otevřené porty, klasifikační indicie a omezení detekce. Vault je zatím interní offline úložiště aplikace; export/synchronizace a plnohodnotný editor Markdownu budou následovat. Odinstalace aplikace smaže její privátní data.


## Okolní Wi-Fi sítě a připojení

Karta **Wi-Fi okolí** zobrazuje SSID, BSSID, RSSI, pásmo, frekvenci, kanál, šířku kanálu, bezpečnostní schopnosti přístupového bodu a stáří výsledku. Po potvrzeném novém skenu Androidem se automaticky uloží český Markdown report do `ethical-world-vault/Skeny/` a přidá se odkaz do indexu.

Detail přístupového bodu a lokální inventář jsou dostupné přímo v aplikaci. Aplikace v této verzi nepřesměrovává uživatele do externí aplikace pro připojení k síti; vlastní připojení přes Android WifiNetworkSpecifier zatím není implementováno. Aplikace nezkouší hesla, neobchází zabezpečení, neprovádí deautentizaci a neukládá Wi-Fi hesla.

## Vizuální rozhraní

Verze 0.8.0 používá tmavý navy vzhled RabbitHollow, tyrkysový akcent, kontrastní typografii a oddělený radarový přehled. Rozhraní je stále ve fázi iterace; vzhled a chování je potřeba ověřit na fyzickém telefonu s různými velikostmi displeje.


## Bluetooth Low Energy Intelligence

Karta **Bluetooth** provádí časově omezené pasivní BLE skenování přes Android BluetoothLeScanner. Zobrazuje vysílaný název (pokud je přítomen), adresu, RSSI, Service UUID a Manufacturer ID. V detailu lze uložit alias, poznámky a oblíbené zařízení, navázat uživatelem vyžádané GATT spojení, zobrazit služby a charakteristiky a číst charakteristiky označené jako READ. Aplikace automaticky nic nezapisuje ani nepáruje.

GATT připojení závisí na dostupnosti zařízení, jeho oprávněních a implementaci služby; některé periferie připojení odmítnou nebo vyžadují zabezpečené párování. BLE není totéž co kompletní Bluetooth inventář. Klasická Bluetooth zařízení bez BLE reklam, neaktivní zařízení a zařízení mimo dosah se nemusí objevit. Náhodné BLE adresy mohou komplikovat dlouhodobé sledování identity. Výrobce/model se nesmí odvozovat pouze z RSSI nebo názvu; identifikátory jsou indicie.

Android 12+ vyžaduje oprávnění `BLUETOOTH_SCAN` a `BLUETOOTH_CONNECT`. Starší verze Androidu používají pro BLE skenování oprávnění polohy. Uživatel musí Bluetooth zapnout v systému.

## Vlastní indikátory činnosti

Při Wi-Fi, LAN a BLE skenování se zobrazuje vlastní pulzující stavový panel s animovaným indikátorem, popisem aktuální činnosti a průběhovou lištou. Indikátor zobrazuje stav aplikace; systém Android může sken omezit nebo odmítnout.


## Privacy Mode / Stealth

Aplikace obsahuje volitelný režim soukromí, který je ve výchozím stavu zapnutý. Při zapnutí se nové Wi-Fi, LAN a BLE reporty neukládají do lokálního Markdown Vaultu. Již existující reporty se nemažou. Aplikace v této verzi neobsahuje reklamní ani analytické SDK a skenovací data neodesílá do vzdáleného analytického backendu. Android Auto Backup je vypnutý.

Tento režim nezajišťuje anonymitu ani neviditelnost v síti. Router a další síťová zařízení mohou zaznamenat IP/MAC adresu a síťovou aktivitu; BLE vysílání okolních zařízení může být zachyceno a Android může evidovat systémové události. Pro náhodnou MAC adresu Wi-Fi použij systémové nastavení Androidu. Aplikace MAC adresy nepodvrhuje, neobchází síťové kontroly a neskrývá provoz před správcem sítě.


## Offline PCAP / PCAPNG forenzní analýza (0.9.0)

Na kartě **PCAP** lze vybrat soubor PCAP nebo PCAPNG a analyzovat jej lokálně. Parser podporuje klasický PCAP v little/big endian variantě a PCAPNG bloky Section Header, Interface Description, Enhanced Packet a Simple Packet. Analýza zobrazuje počet paketů, IPv4/IPv6, TCP/UDP/ICMP/ARP, nejaktivnější koncové body a nejčastější porty. Zpracování je omezeno na 64 MiB vstup a 250 000 paketů. Zpracovávají se síťové hlavičky a metadata, nikoli aplikační payloady. Výsledek není automatická detekce malwaru ani úplná rekonstrukce relací.

## Interní ovládání a lokální data

Běžné funkce aplikace neotevírají externí aplikace ani systémový share sheet. Wi-Fi a BLE mají interní detail a lokální inventář. LAN exporty se ukládají do privátní složky aplikace. Import PCAP využívá systémový výběr souboru Androidu, protože přístup k uživatelem zvolenému souboru vyžaduje systémový grant URI; samotná analýza i výsledky zůstávají v aplikaci. Android může stále zobrazit vlastní dialog oprávnění. Polohové služby musí uživatel povolit v systémovém panelu Androidu.

## Změny 0.9.0

- Interní BLE GATT prohlížeč: připojení k vybranému BLE zařízení, přehled služeb a charakteristik, explicitní čtení READ hodnot.
- Offline import a analýza PCAP / PCAPNG bez odesílání dat na server.
- Interní ukládání LAN JSON/CSV exportů bez share sheetu.
- Odstraněna navigace z aplikace do nastavení Wi-Fi a polohy; systémové oprávnění a přepnutí polohových služeb zůstává pod kontrolou Androidu.


## Verze 0.10.0 – nový design aplikace

- Nová úvodní obrazovka **Command Center** místo přímého otevření Wi-Fi skeneru.
- Nová navigace: Přehled, Wi-Fi, LAN, BLE a Nástroje.
- Přehledové karty pro Wi-Fi, LAN Discovery, Bluetooth Intelligence a PCAP Forensics.
- Nový horní panel, indikátor aktivního Stealth režimu a vlastní ikona RabbitHollow.
- Doplňkové nástroje (3D mapa, PCAP, dokumentace a privacy) jsou seskupené v samostatném pracovním hubu.
- Zpřesněný popis Stealth Mode: potlačuje automatické reporty a změnovou historii, ale nezajišťuje anonymitu vůči síti, operátorovi, BLE skenerům ani Androidu.

Tato verze mění hlavní obrazovku, navigaci a vizuální hierarchii aplikace. Funkční moduly z verze 0.9.0 zůstávají zachovány.
