# Network Security Toolkit — síťová diagnostika pro Android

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

## Vlastní IP adresy a ochrana před skenováním sebe sama

Aplikace načítá IP adresy aktivního síťového spojení telefonu z Android Connectivity API a zobrazuje je v sekci **Vlastní adresy zařízení**. Modul `LocalAddressExclusion` poskytuje kontrolu `isOwnAddress()`, kterou musí LAN skener použít před zařazením každého cíle do skenovací fronty.

Důležité: aktuální verze zatím neobsahuje aktivní LAN IP skener. Detekce adres je implementovaná a připravená pro jeho integraci; nelze proto tvrdit, že aplikace již nyní při LAN skenu vynechává vlastní IP. Detekce vychází z aktivního síťového spojení Androidu a může se změnit při přepnutí Wi-Fi, mobilních dat nebo VPN.


## Objevování zařízení v lokální síti

Na kartě **LAN** lze spustit vícefázové zjišťování dostupných hostů v IPv4 podsíti aktuálního síťového připojení telefonu. Aplikace:

- zjistí IPv4 adresu a prefix aktivního rozhraní přes Android Connectivity API;
- automaticky vynechá vlastní IP adresy telefonu;
- z bezpečnostních důvodů přijímá automatický rozsah pouze /24 až /30 (nejvýše 254 host adres);
- testuje adresy souběžně s omezením počtu souběžných požadavků;\n- kombinuje systémový test dostupnosti s TCP connect sondami 36 běžných portů pro správu, sdílení, tisk, multimédia a některé mobilní služby;
- vypíše hosty, kteří odpověděli systémovým testem dostupnosti **nebo** přijali TCP spojení na některém testovaném portu;
- umožní zkopírovat IP adresu nalezeného zařízení.

### Důležitá omezení detekce

Implementace kombinuje `InetAddress.isReachable()` s TCP connect sondami 36 vybraných portů. Android negarantuje, že `isReachable()` provede čistý ICMP Echo Request; podle systému a oprávnění může použít jiný mechanismus dostupnosti. TCP odpověď potvrzuje dostupnost konkrétní služby, nikoli ICMP ping. Výsledek proto označujeme jako **detekci dostupného hostitele**, nikoli jako garantovaný ICMP ping. Sondy pouze navazují a ihned zavírají TCP spojení; neposílají aplikační payloady. Paralelismus je omezen zvlášť pro hosty a porty. Firewall, izolace klientů na Wi-Fi, spánek zařízení nebo blokování echo odpovědí mohou způsobit falešně negativní výsledek. Zařízení, které neodpoví, nemusí být vypnuté.

Automatické prohledávání širších sítí než /24 je záměrně odmítnuto. Sken používej pouze v síti, kterou vlastníš nebo máš výslovné oprávnění spravovat.


## Identifikace zařízení

Aplikace při zobrazení výsledků používá konzervativní heuristiky nad hostname a otevřenými TCP porty. Zobrazuje také názvy služeb odvozené z portů a souhrnný počet možných mobilních zařízení, pokud tomu odpovídají indicie (například hostname nebo porty 5555/62078). Tyto indicie nejsou důkazem konkrétního operačního systému, výrobce ani modelu. MAC/OUI identifikace závisí na omezeních Androidu; mDNS/Bonjour a SSDP/UPnP discovery jsou implementované jako doplňkové zdroje. Zařízení připojená pouze přes Bluetooth (například některá bezdrátová sluchátka) se v IP skenu nemusí objevit vůbec.

## Ethical World Markdown Vault

Po dokončení každého LAN skenu aplikace automaticky vytvoří český Markdown report v privátním úložišti aplikace: `ethical-world-vault/Skeny/`. Index historie je v `ethical-world-vault/INDEX.md`. Report obsahuje rozsah, datum, počet prověřených adres, seznam zařízení, otevřené porty, klasifikační indicie a omezení detekce. Vault je zatím interní offline úložiště aplikace; export/synchronizace a plnohodnotný editor Markdownu budou následovat. Odinstalace aplikace smaže její privátní data.


## Okolní Wi-Fi sítě a připojení

Karta **Wi-Fi okolí** zobrazuje SSID, BSSID, RSSI, pásmo, frekvenci, kanál, šířku kanálu, bezpečnostní schopnosti přístupového bodu a stáří výsledku. Po potvrzeném novém skenu Androidem se automaticky uloží český Markdown report do `ethical-world-vault/Skeny/` a přidá se odkaz do indexu.

Tlačítko **Připojit přes Android** otevře systémové nastavení Wi-Fi. Uživatel v něm vybere konkrétní síť a zadá heslo, pokud je vyžadováno. Aplikace nezkouší hesla, neobchází zabezpečení, neprovádí deautentizaci a neukládá Wi-Fi hesla. Android ponechává výběr sítě, ověření i potvrzení připojení pod kontrolou uživatele. Uživatel smí připojovat pouze sítě, ke kterým má oprávnění.

## Vizuální rozhraní

Verze 0.4.0 používá tmavý grafitový vzhled, zelený akcent, kontrastní typografii a oddělený radarový přehled. Rozhraní je stále ve fázi iterace; vzhled a chování je potřeba ověřit na fyzickém telefonu s různými velikostmi displeje.


## Bluetooth Low Energy Intelligence

Karta **Bluetooth** provádí časově omezené pasivní BLE skenování přes Android BluetoothLeScanner. Zobrazuje vysílaný název (pokud je přítomen), adresu, RSSI, Service UUID a Manufacturer ID. Po dokončení vytvoří český Markdown report v Ethical World Vaultu. Sken neprovádí párování, GATT připojení ani čtení dat ze zařízení.

BLE není totéž co kompletní Bluetooth inventář. Klasická Bluetooth zařízení bez BLE reklam, neaktivní zařízení a zařízení mimo dosah se nemusí objevit. Náhodné BLE adresy mohou komplikovat dlouhodobé sledování identity. Výrobce/model se nesmí odvozovat pouze z RSSI nebo názvu; identifikátory jsou indicie.

Android 12+ vyžaduje oprávnění `BLUETOOTH_SCAN` a `BLUETOOTH_CONNECT`. Starší verze Androidu používají pro BLE skenování oprávnění polohy. Uživatel musí Bluetooth zapnout v systému.

## Vlastní indikátory činnosti

Při Wi-Fi, LAN a BLE skenování se zobrazuje vlastní pulzující stavový panel s animovaným indikátorem, popisem aktuální činnosti a průběhovou lištou. Indikátor zobrazuje stav aplikace; systém Android může sken omezit nebo odmítnout.


## Privacy Mode / Stealth

Aplikace obsahuje volitelný režim soukromí, který je ve výchozím stavu zapnutý. Při zapnutí se nové Wi-Fi, LAN a BLE reporty neukládají do lokálního Markdown Vaultu. Již existující reporty se nemažou. Aplikace v této verzi neobsahuje reklamní ani analytické SDK a skenovací data neodesílá do vzdáleného analytického backendu. Android Auto Backup je vypnutý.

Tento režim nezajišťuje anonymitu ani neviditelnost v síti. Router a další síťová zařízení mohou zaznamenat IP/MAC adresu a síťovou aktivitu; BLE vysílání okolních zařízení může být zachyceno a Android může evidovat systémové události. Pro náhodnou MAC adresu Wi-Fi použij systémové nastavení Androidu. Aplikace MAC adresy nepodvrhuje, neobchází síťové kontroly a neskrývá provoz před správcem sítě.
