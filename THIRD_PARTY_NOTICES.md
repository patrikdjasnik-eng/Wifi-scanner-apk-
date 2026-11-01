# Poznámky k inspiraci a licencím

Při návrhu lokálního discovery byly prostudovány veřejně dostupné projekty:

- [usamaiqb/network-scanner](https://github.com/usamaiqb/network-scanner) — GPL-3.0. Inspirace vícezdrojovým discovery, DNS-SD, SSDP/UPnP, fázováním skenu, detailním zobrazením zařízení a offline přístupem k vendor databázi.
- [PortableDiag/LAN-Scanner](https://github.com/PortableDiag/LAN-Scanner) — projektový přehled inspirující live výsledky, stavové fáze, oblíbená zařízení, filtrování a export.
- [janisxyz/lanpulse](https://github.com/janisxyz/lanpulse) — inspirace automatickým výběrem síťového rozsahu, paralelním skenem, rychlým/hlubokým profilem a RTT.
- [aaronjwood/PortAuthority](https://github.com/aaronjwood/portAuthority) — GPL-3.0. Inspirace rychlým paralelním port scanningem, servisní identifikací a síťovými diagnostickými nástroji.

## Implementace v tomto repozitáři

V tomto repozitáři jsou použity vlastní implementace nad veřejnými Android/Java API. Zdrojový kód výše uvedených projektů nebyl kopírován ani vložen do aplikace. Z jejich veřejných popisů a chování byly převzaty pouze obecné návrhové principy a seznamy kategorií funkcí.

Zejména GPL-3.0 projekty nebyly použity jako zdroj přebíraného kódu. Pokud by se v budoucnu přebíral konkrétní zdrojový kód, je nutné nejprve vyhodnotit jeho licenci, kompatibilitu s licencí tohoto projektu a splnit povinnosti včetně zachování copyrightu a poskytnutí odpovídajících zdrojových kódů.

Aplikace zůstává lokální diagnostickou pomůckou. Skenování používej pouze v sítích, které vlastníš nebo máš oprávnění spravovat.
