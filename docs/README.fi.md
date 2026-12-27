# MotionFrame (suomeksi)

**Liikkeestä heräävä kuvakehys vanhoille Android-tableteille, kuvat omasta [Immich](https://immich.app)-kirjastosta.**
Etukamera huomaa, kun joku tulee huoneeseen, ja herättää näytön. Kun huone on ollut tyhjä hetken, näyttö sammuu.
Ei Googlen palveluja, ei pilveä.

Projekti tunnettiin aiemmin nimellä *Kuvakehys*. Sovelluksen sisäinen tunniste `fi.zukovits.kuvakehys` on säilytetty,
jotta vanhat asennukset päivittyvät.

## Ominaisuudet

- Kuvat Immichin jakolinkistä ja paikallinen välimuisti
- Ristihäivytys, Ken Burns -liike ja pystykuvat rinnakkain
- Tänä päivänä vuosia sitten ja uusien kuvien painotus
- Kuvan päivämäärä, paikka ja henkilöt sekä kello, sää ja kalenteri
- Liiketunnistus etukameralla, valmiustila, automaattinen kirkkaus ja yöaikataulu
- **Teemat:** lyhyt animaatio kuvien päällä tasatunnein: uusivuosi lähtölaskentoineen, joulu (kertyvä lumi ja
  joulupukin reki), ystävänpäivä, pääsiäinen, halloween, kansallispäivät liehuvine lippuineen, juhannus, vappu sekä
  muiden maiden juhlia (kiitospäivä, kuun uusivuosi, diwali, holi, hanukka, eid…). Lisäksi syntymäpäivät, omat
  päivät, vuodenajat ja kevyt lumisade, kun ulkona oikeasti sataa. Maa-asetus valitsee paikalliset juhlat.
  Omat päivät: `12.3 Anna; 24.12.1990 Matti; 20.8 !Hääpäivä`.
- Kioskitila (device owner), iPadOS-tyyliset asetukset englanniksi ja suomeksi
- Home Assistant -tapahtumat ja -ohjaus sekä selainetäohjaus
- Päivitykset verkon yli [apkdock](https://github.com/jaku00/apkdock)-palvelimelta

## Tietoturva

Päivitys asennetaan vain, jos APK on tämä sama sovellus, se on allekirjoitettu samalla avaimella ja se on
uudempi versio. Tabletin HTTP-palvelin hyväksyy komennot vain POST-pyyntöinä omalta sivultaan tai muulta kuin
selaimelta. Se hylkää vieraat palvelinnimet (DNS rebinding), suojaa asetuslomakkeen tunnisteella ja voi vaatia
käyttöavaimen (Asetukset → Home Assistant → Käyttöavain). Viimeisin kaatuminen näkyy kohdassa Asetukset →
Järjestelmä. Lisätiedot: [SECURITY.md](../SECURITY.md).

## Käyttöönotto lyhyesti

1. Ota tabletista USB-virheenkorjaus käyttöön (Koontiversio 7 kertaa → Kehittäjäasetukset).
2. Kopioi `scripts/windows` omaan kansioon, pura Platform-Tools sen alikansioon `platform-tools` ja lisää
   `MotionFrame.apk` samaan kansioon.
3. Palauta tehdasasetukset ja ohita tilit ja näytön lukitus käyttöönotossa (kioskitila vaatii laitteen ilman tilejä).
4. Aja `01_diagnostics.bat`, `02_debloat.bat` ja `03_install.bat`.
5. Avaa asetukset pitämällä sormea näytöllä ja anna Immich-jakolinkki. Kielen voi valita kohdassa *Järjestelmä → Kieli*.

Tarkemmat ohjeet, asetukset, Home Assistant -esimerkki ja rakennusohjeet: [README.md](../README.md).
