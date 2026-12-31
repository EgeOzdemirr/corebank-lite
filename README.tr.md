[English](README.md) | **Türkçe**

# corebank-lite

[![CI](https://github.com/EgeOzdemirr/corebank-lite/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/EgeOzdemirr/corebank-lite/actions/workflows/ci.yml)
[![Kalite kapısı](https://sonarcloud.io/api/project_badges/measure?project=EgeOzdemirr_corebank-lite&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=EgeOzdemirr_corebank-lite)

Bir banka parayı asla kaybetmemeli ya da yoktan var etmemelidir. Her havale iki kez (borç ve alacak) kaydedilmeli ve
toplamı sıfır olmalı, eşzamanlı iki istek birbirinin bakiyesinin üzerine yazmamalı, her iş değişikliği denetlenebilir
bir olay bırakmalı ve sonradan eklenecek bir uyum (compliance) bileşeni bu olayları, üreten servisler yeniden
yazılmadan okuyabilmelidir. **corebank-lite** bu güvenceler üzerine kurulmuş küçük bir çekirdek bankacılık sistemidir:
çift taraflı defter (double-entry ledger), iyimser kilitleme (optimistic locking), transactional outbox ve sürümlü olay
sözleşmeleri olan Spring Boot mikroservisleri. Olay sözleşmeleri ilk haftadan, aynı depoda yer alacak bir işlem izleme
(transaction monitoring) bileşeni düşünülerek tasarlandı.

> **Kişisel veri işlenmez.** Tüm adlar, TCKN'ler ve IBAN'lar sentetiktir. TCKN ve IBAN'lar kontrol hanesi
> algoritmalarını sağlar ama rastgele üretilir; IBAN'lar atanmamış banka kodu `99999`'u kullanır.

Bu belge İngilizce [README.md](README.md)'nin çevirisidir. ADR'ler ve `docs/` altındaki diğer belgeler İngilizcedir.

## Demo

![Yönetim paneli: bir checker büyük bir havaleyi onaylar, bir ters kayıt istenir ve başka bir checker onaylar, denetim izi doğrulanır](docs/demo/demo.gif)

GIF (33 saniye), `scripts/demo-gif.sh` tarafından kendine ait bir compose projesinde, `corebank-demo`'da kaydedilir;
script bitince bu projeyi siler. Önce kendi yığınınızı durdurun (`docker compose stop`): Docker'ın belleği ikisini
birden taşımaz ve sizinki çalışırken script başlamayı reddeder.

```bash
./scripts/demo-gif.sh
```

[Çalıştırma](#çalıştırma) adımından sonra sistemde yaklaşık on dakikalık bir gezinti; yalnız sentetik veriyle.

**1. Demo verisini yükleyin.** Tek komut, bir istemcinin yapacağı gibi gateway üzerinden üç hesap açar ve dört havale
yapar ([scripts/demo-data.sh](scripts/demo-data.sh)); kendi konteynerinde çalıştığı için host'ta araç gerekmez:

```bash
docker compose --profile demo run --rm demo-data
```

Her hesabı ve havaleyi kimliği ve durumuyla yazar: `accountadmin1`, `customer1` (Zeynep Arslan) için iki, `customer2`
(Mehmet Demir) için bir hesap açar; `customer1` Mehmet'e 1250.00 ve 750.00 TRY gönderir, ikisi de 50000.00 TRY'lik
onay eşiğinin altında olduğu için hemen `POSTED` olur; kendi birikim hesabına gönderdiği 60000.00 TRY ise bir checker
bekler (`PENDING_APPROVAL`); Mehmet 300.00 TRY geri gönderir (`POSTED`). Her istek, ilk satırda yazılan, koşunun
`demo-<zaman>` önekiyle başlayan bir korelasyon kimliği (correlation id) taşır. Her koşu yeni hesaplar açar, yani
yeniden çalıştırmak bir takım daha ekler.

**2. Büyük havaleyi onaylayın (maker-checker).** Maker-checker: işlemi başlatan (maker) ile onaylayan (checker) farklı
kişiler olmalıdır. Paneli <http://localhost:4200> adresinde açın ve demo parolasıyla `checker1` olarak girin.
**Approvals** 60000.00'lık havaleyi listeler; onaylayın, teyit edin, havale `POSTED` olur. Personelin havalelere her
bakışı bir gerekçeyle denetim izine kaydedilir (ADR-0037); bu sayfada gerekçe her zaman işlem incelemesidir. Maker kendi
havalesini asla onaylayamaz, müşteri ise panele hiç giremez.

**3. Bir havaleyi ters kayda alın (yine maker-checker, ADR-0016).** Çıkış yapın, `reverser1` olarak girin,
**Transfers**'ı açın, bakma gerekçenizi seçin, `POSTED`'a göre süzün ve 750.00'lık havalenin ters kaydını (reversal)
`DUPLICATE_TRANSFER` gerekçesiyle isteyin. `checker2` olarak girin: **Reversals** da gerekçe sorar ve bekleyen talebi
gösterir; onaylayın. Ters kayıt `POSTED`, havale `REVERSED` olur: yeni bir muhasebe kaydı (posting) parayı geri taşır,
defter ikisini de tutar (ADR-0002).

**4. Bakiyeleri görün.** `accountadmin1` olarak **Accounts**'u açın ve bir gerekçe seçin; gerekçe, açtığınız her sayfayla
birlikte denetim izine kaydedilir (ADR-0037). Sayfa, dört havale ve ters kayıttan sonra Zeynep'in ve Mehmet'in hesapları
dahil her hesabı bakiyesiyle gösterir.

**5. Denetim izine bakın (ADR-0010, ADR-0011, ADR-0021).** `auditor1` olarak **Audit trail**'i açın ve bir gerekçe
seçin; gerekçe, okuduğunuz her sayfayla birlikte denetim izine kaydedilir. Sayfa yukarıdaki adımların her olayını en
yeniden başlayarak listeler; IBAN'lar son dört hanesine, adlar baş harflerine indirilmiştir. Script'in
yazdığı bir korelasyon kimliğine göre süzün (örneğin `demo-<zaman>-duplicate`) ve bir havalenin olaylarını görün,
sonra **Verify the chain**: `VALID` ve doğrulanan denetim kaydı sayısı.

**6. Bir havaleyi Jaeger'de izleyin (ADR-0019).** <http://localhost:16686> adresinde `gateway` servisinde
`POST /api/v1/transfers` arayın: tek bir iz (trace) gateway'den transfer-service'e ve account-service'teki gRPC
muhasebe kaydına, oradan outbox ve Kafka üzerinden audit-service ve notification-service'e uzanır.

**7. Grafana'ya bakın (ADR-0018).** <http://localhost:3000> adresinde (kullanıcı `admin`, `GRAFANA_ADMIN_PASSWORD`)
"corebank-lite overview" panosu yukarıdaki adımların trafiğini, gecikmeyi, outbox'ı, inceleme kuyruklarını ve çalan
alarmları gösterir. "corebank-lite monitoring and controls" panosunda AML uyarıları ve vakaları, her BT kontrolünün son
sonucu ve denetim izinin durumu vardır. <http://localhost:9095> adresindeki Prometheus alarm kurallarını listeler.

**8. Mutabakatı çalıştırın (ADR-0023).** Mutabakat her bakiyeyi saat 02:00'de defterle karşılaştırır. Bir koşuyu hemen
görmek için beş dakikada bir çalışmasını sağlayın ve account-service'i yeniden oluşturun:

```bash
grep -q "^RECONCILIATION_CRON=." .env || echo "RECONCILIATION_CRON=0 */5 * * * *" >> .env
docker compose up -d --wait account-service
```

Beş dakika içinde Grafana son koşuyu dengeli olarak gösterir, API de öyle (`token` yardımcısı için
[docs/inside-the-setup.md](docs/inside-the-setup.md) (İngilizce) içindeki Identity bölümüne bakın;
`COREBANK_DEMO_USER_PASSWORD` `.env`'den export edilmiş olmalı):

```bash
curl -s -H "Authorization: Bearer $(token auditor1)" localhost:8083/ops/reconciliation-runs | jq '.runs[0]'
```

Gece koşusuna dönmek için `.env`'deki `RECONCILIATION_CRON` satırını silin ve account-service'i yeniden oluşturun.

**9. Bir kara para vakası inceleyin (ADR-0028, ADR-0032).** İkinci bir komut, işlem izlemenin fark edeceği havaleler
yapar ([scripts/demo-alerts.sh](scripts/demo-alerts.sh)), alarmları bekler ve yazar:

```bash
docker compose --profile demo run --rm demo-alerts
```

Zeynep yeni bir hesaptan her biri onay eşiğinin hemen altında 46500.00, 48000.00 ve 49000.00 TRY gönderir: parçalı işlem
(structuring) için bir alarm (R01) ve yeni hesaptan çıkan her büyük havale için birer alarm (R04). Mehmet az önce açılmış
bir hesaptan 40000.00 TRY gönderir (R04). Sentetik AB yaptırım listesindeki bir adla bir hesap daha açılır ve Mehmet'ten
ödeme alır: aynı liste girişi için iki alarm (R05). Her koşu yeni hesaplar açar ve bir takım daha ekler.

Panele AML personelinin parolasıyla (`COREBANK_AML_USER_PASSWORD`) `amlanalyst1` olarak girin. **Alerts**, neden
baktığınızı seçtikten sonra kuyruğu listeler; gerekçe, açtığınız her alarm ve vakayla birlikte denetim izine kaydedilir,
size atanmış açık vaka için sorulmaz (ADR-0038). Bir R05 alarmını, sonra ondan bir vaka açın: aynı girişteki öteki alarm da vakaya gelir. Vakayı üstlenin ve bir
gerekçe ve notla kapanışını önerin. `amlsupervisor1` olarak girin: **Cases** onay bekleyen kapanışlarla açılır; gerekirse
tarafları bir gerekçeyle açın, sonra onaylayın ya da geri gönderin. Zeynep'in R01 alarmıyla açılan vaka, R04 alarmları
karar beklerken kapatılamaz: onları vakaya ekleyin ya da reddedin.

Kapanan her vakanın bir kanıt paketi vardır (ADR-0034): vakanın sayfasındaki **Download the evidence pack** onu indirir.
Şu komut, indirilen dosyayı denetim izindeki özetle karşılaştırır; özeti `auditor1` olarak okur:

```bash
COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-) \
  scripts/verify-evidence-pack.sh ~/Downloads/case-<vaka kimliği>.zip
```

Kararların yazılı gerekçeleri ile adlar ve IBAN'lar pakette şifreli durur: iki ayrı dosyada, her biri kendi anahtarıyla.
Bir anahtar, saklama süresi dolunca imha edilir; paket bundan önce de sonra da doğrulanabilir. `--open notes`, notların
anahtarını kayda geçerek `auditor1` olarak ister ve notları yazdırır:

```bash
COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-) \
  scripts/verify-evidence-pack.sh --open notes ~/Downloads/case-<vaka kimliği>.zip
```

Adlar ve IBAN'lar denetçilere hiç açılmaz. `--open parties` onların anahtarını `amlsupervisor1` olarak ister:

```bash
COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-) \
  COREBANK_AML_USER_PASSWORD=$(grep '^COREBANK_AML_USER_PASSWORD=' .env | cut -d= -f2-) \
  scripts/verify-evidence-pack.sh --open parties ~/Downloads/case-<vaka kimliği>.zip
```

**10. BT genel kontrolleri kuralları bozan hesapları bulsun (ADR-0033).** İlk komut Keycloak'a dört sentetik hesap
ekler: çakışan rolleri olan, işten ayrılmış bir çalışana ait olan, kimsenin sahibi olmadığı ve kimsenin kullanmadığı
birer hesap. Yeniden başlatma, kontrolleri altı saatlik sıradaki koşu yerine bir dakika sonra çalıştırır; ardından
`check`, [scripts/itgc-violations.json](scripts/itgc-violations.json) içindeki bütün bulguları arar:

```bash
docker compose --profile demo run --rm itgc-violations seed
docker compose restart itgc-controls
sleep 90
docker compose --profile demo run --rm itgc-violations check
```

Kullanılmayan hesap, bu Keycloak 60 gündür giriş kaydetmiş olana kadar `no answer ... OBSERVED_TOO_SHORT` olarak
görünür: ondan önce kimin kullanılmadığını kimse bilemez ve kontrol kendini temiz saymak yerine bunu söyler.
`itgc-violations remove` dört hesabı siler; sonraki koşu bulgularını çözülmüş olarak işaretler.

Kontrollerin de bütün denetim dönemini kapsayan bir kanıt paketi vardır: her koşu ve bulgu, her kontrolün ne kadar
düzenli çalıştığı ve erişim gözden geçirmeleri. Bunların kimlerle ilgili olduğu pakette şifreli durur; anahtarı yalnız
denetçiler alır. Şu komut `auditor1` olarak bir paket ürettirir, indirir, denetim iziyle karşılaştırır ve şifreli kısmı
yazdırır:

```bash
bash <<'EOF'
export COREBANK_DEMO_USER_PASSWORD=$(grep '^COREBANK_DEMO_USER_PASSWORD=' .env | cut -d= -f2-)
source scripts/demo-client.sh
pack=$(post "$(token auditor1)" /api/v1/itgc/evidence-packs evidence-pack "" | jq --raw-output .id)
curl --fail --silent --header "Authorization: Bearer $(token auditor1)" --output ~/Downloads/itgc-$pack.zip \
  "$GATEWAY_URL/api/v1/itgc/evidence-packs/$pack"
sleep 5
scripts/verify-evidence-pack.sh --open people ~/Downloads/itgc-$pack.zip
EOF
```

## Mimari

```mermaid
flowchart LR
    client([İstemci]) -->|REST| gateway[gateway]
    staff([Personel]) --> panel[frontend/panel<br/>nginx üzerinde Angular]
    panel -->|/api, /audit| gateway
    keycloak -. PKCE girişi .-> panel
    gateway --> account[account-service]
    gateway --> transfer[transfer-service]
    gateway --> audit
    gateway --> openBanking
    gateway -->|/api/v1/aml| aml
    gateway -->|/api/v1/itgc| itgc
    transfer -. gRPC .-> account
    openBanking -. gRPC sorguları .-> account
    openBanking -. gRPC ödeme başlatma .-> transfer
    keycloak[Keycloak<br/>realm corebank] -. JWT .-> gateway

    account --> accountDb[(PostgreSQL<br/>account, ledger_entry,<br/>outbox_event)]
    transfer --> transferDb[(PostgreSQL<br/>transfer, günlük kullanım,<br/>outbox_event)]
    accountDb -->|outbox relay| kafka{{Kafka KRaft<br/>banking.*.v1 topic'leri}}
    transferDb -->|outbox relay| kafka

    kafka --> audit[audit-service]
    audit --> auditDb[(PostgreSQL<br/>audit_record hash zinciri,<br/>processed_events)]
    kafka --> notification[notification-service]
    notification --> notificationDb[(PostgreSQL<br/>notification,<br/>processed_events)]
    openBanking[open-banking-service] --> openBankingDb[(PostgreSQL<br/>consent, payment,<br/>outbox_event)]
    openBankingDb -->|outbox relay| kafka
    kafka -. kendi tüketici grubu .-> aml[services/aml-monitor<br/><i>P4, yapılıyor</i>]
    kafka -. kendi tüketici grubu .-> itgc[services/itgc-controls<br/><i>P4, yapılıyor</i>]
    generator[tools/synthetic-generator<br/><i>P4, yapılıyor</i>] -.-> aml
    customer[customer-service<br/><i>iskelet, kurulmuyor</i>]

    contracts[[contracts<br/>JSON Schema + DTO'lar]] -.- account
    contracts -.- aml
    grpcContracts[[contracts-grpc<br/>.proto + stub'lar]] -.- account
    grpcContracts -.- transfer
```

| Modül | Durum | Sorumluluk |
| --- | --- | --- |
| `contracts` | bitti | Sürümlü olay şemaları (JSON Schema) ve üretilen DTO'lar; `aml-monitor` ile paylaşılır |
| `contracts-grpc` | bitti | İç defter, hesap bilgisi ve ödeme başlatma API'lerinin sürümlü `.proto`'su ve üretilen gRPC stub'ları |
| `libs/crypto` | bitti | Alan şifreleme, anahtarlı hash'ler ve anahtar yükleme (ADR-0014); account-, transfer- ve audit-service paylaşır; yalnız JDK ve Tink (ADR-0001) |
| `libs/evidence` | bitti | Kanıt paketleri: manifesti, tabloları ve raporlarıyla ZIP, gizli dosyaların şifrelenmesi ve anahtarları (ADR-0034); paket üreten servisler paylaşır (ADR-0001) |
| `libs/consumers` | bitti | Kafka reddettiğinde durmak yerine bekleyip yeniden deneyen Kafka tüketicileri (consumer) ve Kafka Streams uygulamaları; `CorebankConsumerNotConsuming` alarmının okuduğu tüketici başına bir metrik (ADR-0010, ADR-0018); olay tüketen servisler paylaşır (ADR-0001) |
| `libs/jobs` | bitti | Zamanlanmış işlerin metrikleri: koşular, sonuçlar, son başarı ve hata, bayatlık sınırı (ADR-0018); zamanlanmış iş çalıştıran servisler paylaşır (ADR-0001) |
| `libs/security` | bitti | Servlet servislerinin erişim token'ları: token kuralları ve çözücü, realm rolleri, 401/403 problem ayrıntıları, yönetim zinciri, iç gRPC için servis hesabı token'ı (ADR-0012, ADR-0013) |
| `libs/outbox` | bitti | Transactional outbox yazıcısı ve Kafka'ya aktarıcısı (relay): bölümleme anahtarı başına sırayla, temizlik ve birikme metriğiyle (ADR-0007); olay yayınlayan servisler paylaşır (ADR-0001) |
| `services/account-service` | bitti | Hesap açma, çift taraflı defter, bakiyeler, transactional outbox ve Kafka'ya aktarıcısı, iç gRPC muhasebe kaydı API'si, personelin hesap görüntülemeleri denetim izine (ADR-0037) |
| `services/transfer-service` | bitti | Havaleler, durum makinesi, maker-checker, limitler, idempotency anahtarları, gRPC ile muhasebe kaydı, Kafka'ya outbox aktarımı, günlük onay süresi dolumu, sonucu bilinmeyen muhasebe kayıtlarının kurtarılması, maker-checker'lı ters kayıtlar, personelin havale ve ters kayıt görüntülemeleri denetim izine (ADR-0037) |
| `services/customer-service` | iskelet | Müşteriler, KYC durumu, sentetik TCKN doğrulama; kurulmuyor, P1 dışında bırakıldı ([P4 devir notu](docs/p4-handover.md), İngilizce) |
| `services/gateway` | bitti | Tek giriş noktası: yönlendirme, Redis'te istemci adresi ve kullanıcı başına istek sınırları (rate limit), token denetimi, reddedilen istekler denetim izine (ADR-0036) |
| `services/audit-service` | bitti | Her olayın yalnız eklenebilen (append-only), hash zincirli denetim izi, zincir doğrulama uç noktası, dead-letter topic |
| `services/notification-service` | bitti | Sonuçlanan, başarısız olan ve ters kayda alınan havaleleri iki hesap sahibine simüle edilmiş e-posta ve SMS ile bildirir; HTTP API'si yok |
| `services/open-banking-service` | bitti | Üçüncü taraf sağlayıcılar için müşteri rızaları: üçüncü taraflar ve müşteriler için rıza API'si, onayda account-service ile sahiplik denetimi, süre dolum işi, verilen ve kapanan rızaların yayınlanması, her okumada rızaya ve account-service'e yeniden bakılan hesap bilgisi (hesaplar, bakiyeler, hareketler) ve ödeme başlatma: müşterinin onayladığı ödemeler transfer-service'in ödeme başlatma API'si üzerinden havaleye dönüşür, canlı izlenir; alıcı bilgisi şifrelenir ve ödeme kesinleşince silinir (ADR-0026) |
| `frontend/panel` | bitti | Personel için yönetim paneli: ayrıcalıksız (root olmayan) kullanıcıyla çalışan nginx üzerinde Angular, PKCE girişi, gateway'e kendi adresi üzerinden erişim (ADR-0022) |
| `services/aml-monitor` | yapılıyor (P4) | İşlem izleme: Kafka Streams'te kurallar, yaptırım taraması, risk skoru, ikinci kişi onaylı vakalar (ADR-0028). Şimdilik hesap ve transfer topic'lerini olay zamanında, her olayı bir kez okur, geçersiz olayları dead-letter topic'ine gönderir ve R01-R06 kurallarının (parçalı işlem, hızlı geçiş, uyuyan ve yeni hesap, yaptırım taraması, gidiş-dönüş) alarmlarını kural sürümleriyle üretip saklar, her müşterinin risk skorunu dökümüyle tutar; AML personeli (`AML_ANALYST`, `AML_SUPERVISOR`) bunları gateway üzerinden okur. Yanlış bir yaptırım eşleşmesi beyaz listeye alınabilir: analist önerir, süpervizör onaylar, sonraki eşleşmeler bastırılmış olarak kaydedilir; bir liste değişince bütün hesap sahipleri yeniden taranır (ADR-0031). Bir alarmı ya tek analist gerekçeyle reddeder (retlerin bir örneklemi incelenir; yaptırım alarmı böyle reddedilemez) ya da alarm vakaya dönüşür; vakanın kapanışını, vakada çalışmamış bir süpervizör onaylar (ADR-0032); taraflar maskeli gösterilir, açık değerler yalnız kayda geçen bir gerekçeyle açılır. Alarmlara, vakalara, risk skoruna ve beyaz listeye her bakış gerekçesiyle denetim izindedir (ADR-0038). Bir vaka şüpheli işlem bildirimi taslağıyla da kapanabilir; taslak simülasyondur, hiçbir yere gönderilmez. Her kapanış, özeti denetim izinde duran bir kanıt paketi (PDF ve CSV) bırakır (ADR-0034). AML personeli bunların hepsini panelden yapar |
| `services/itgc-controls` | yapılıyor (P4) | P1'in ve işlem izlemenin BT genel kontrolleri; denetlediği sistemlerden bağımsızdır: servis onları okur ve yalnız kendi veritabanına yazar (ADR-0033). Şimdilik sürümlü görevler ayrılığı matrisini tutar ve altı saatte bir bütün hesapları bu matrise göre test eder (ITGC-SOD-01); sentetik bir İK listesiyle karşılaştırarak ayrılanların hesaplarını, sahipsiz ve kullanılmayan hesapları ve unvanın gerektirmediği rolleri bulur (ITGC-AR-01). Erişim gözden geçirmesinde, gözden geçirenler her hesabın erişiminin kalıp kalmayacağına karar verir, kendi hesapları hariç; gözden geçirenlerin erişimine bilgi güvenliği karar verir. ITGC-AR-01 kaldırılması gerekenleri izler ve birbirini onaylayan iki kişiyi raporlar. Ayrıca Keycloak ve PostgreSQL'deki her ayrıcalıklı hesabın beyan edilmiş bir sahibi ve gerekçesi olduğunu (ITGC-AR-02) ve `main`'deki her değişikliğin başka birinin onayladığı, zorunlu kontrolleri yeşil bir pull request'ten geldiğini (ITGC-CM-01; GitHub'dan isteğe bağlı, salt okunur bir token'la okunur) da denetler. Gece mutabakatının son 26 saatte koşup dengeli çıktığını (ITGC-OPS-01) ve denetim zinciriyle konu dizininin bozulmadığını (ITGC-OPS-02) da gateway üzerinden denetler. Olaylardan, kimsenin kendi transferini ya da ters kaydını onaylamadığını (ITGC-APP-01) ve kapanan her vakayı, üzerinde çalışmamış birinin gerekçeyle onayladığını (ITGC-APP-02) denetler; okuyamadığı bir olay atlanmaz, bulgu olur. ITGC-DAT-01, karara bağlanan alarmların kayıtlarının ve anahtarlarının saklama süresi dolunca silindiğini, daha önce silinmediğini denetler. Her sonuç sürümlü bir denetim dönemi içindir; dönem öncesinde olanlar ayrıca listelenir. İkinci bir geliştiricinin olmaması gibi sahibinin kabul ettiği bir risk her raporda gerekçesi, telafi edici kontrolleri ve bitiş tarihiyle "kabul edilmiş" olarak kalır. Her çalışma bulgularını ve tekrarlanabilir bir örneklemi saklar, sonucu denetim zincirine girer; istek üzerine bütün dönemin, özeti denetim izinde duran bir kanıt paketi üretilir (ADR-0034) |
| `tools/synthetic-generator` | yapılıyor (P4) | Etiketli şüpheli örüntüler içeren sentetik olaylar; P4 P1 olmadan çalışır ve ölçülür (ADR-0028). Şemalara göre denetlenen ve aynı seed için hep aynı olan hesap açılışları ve gerçekleşen transferler üretir; parçalı işlem, hızlı geçiş, uyuyan hesap ve yeni hesap örüntülerini ve bunların "neredeyse" örneklerini dosyaya ya da Kafka'ya yazar |
| `infra/k8s` | bitti | Servislerin Kustomize manifestleri, yerelde kind üzerinde çalışır (ADR-0027) |
| `e2e-tests` | bitti | Bütün sistemin konteyner olarak uçtan uca testleri ve tarayıcıda panel (`-Pe2e`) |
| `load-tests` | bitti | Gateway üzerinden havalelerin k6 yük testi, ardından bir mutabakat ([performans](docs/performance.md), İngilizce) |

## Çalıştırma

Gerekenler: Compose ile Docker ve anahtarlar için `openssl`. JDK 21 yalnız testleri ya da bir servisi Docker dışında
çalıştırmak için; `curl` ve `jq` yalnız aşağıdaki API örnekleri için gerekir.

### Her şeyi başlatma

`.env`'i örnekten oluşturun ve boş bıraktığı her anahtarı ve parolayı üretin. Her satır anahtarını yalnız `.env`'de
henüz değeri yoksa ekler, yani satırları yeniden çalıştırmak hiçbir değeri değiştirmez:

```bash
[ -f .env ] || cp .env.example .env
scripts/update-env.sh
grep -q "^POSTGRES_ADMIN_PASSWORD=." .env || echo "POSTGRES_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^ACCOUNT_DB_PASSWORD=." .env || echo "ACCOUNT_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^TRANSFER_DB_PASSWORD=." .env || echo "TRANSFER_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^AUDIT_DB_PASSWORD=." .env || echo "AUDIT_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^NOTIFICATION_DB_PASSWORD=." .env || echo "NOTIFICATION_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^OPEN_BANKING_DB_PASSWORD=." .env || echo "OPEN_BANKING_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^AML_DB_PASSWORD=." .env || echo "AML_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^ITGC_DB_PASSWORD=." .env || echo "ITGC_DB_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^ACCOUNT_PII_KEYS=." .env || echo "ACCOUNT_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^ACCOUNT_TCKN_INDEX_KEY=." .env || echo "ACCOUNT_TCKN_INDEX_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^TRANSFER_PII_KEYS=." .env || echo "TRANSFER_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^TRANSFER_IDEMPOTENCY_HMAC_KEY=." .env || echo "TRANSFER_IDEMPOTENCY_HMAC_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^AUDIT_PII_KEYS=." .env || echo "AUDIT_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^AUDIT_SUBJECT_INDEX_KEY=." .env || echo "AUDIT_SUBJECT_INDEX_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^OPEN_BANKING_PII_KEYS=." .env || echo "OPEN_BANKING_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^AML_PII_KEYS=." .env || echo "AML_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^ITGC_PII_KEYS=." .env || echo "ITGC_PII_KEYS=1:$(openssl rand -base64 32)" >> .env
grep -q "^AML_IBAN_INDEX_KEY=." .env || echo "AML_IBAN_INDEX_KEY=$(openssl rand -base64 32)" >> .env
grep -q "^REDIS_TRANSFER_SERVICE_PASSWORD=." .env || echo "REDIS_TRANSFER_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^REDIS_GATEWAY_PASSWORD=." .env || echo "REDIS_GATEWAY_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KEYCLOAK_ADMIN_PASSWORD=." .env || echo "KEYCLOAK_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^COREBANK_DEMO_USER_PASSWORD=." .env || echo "COREBANK_DEMO_USER_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^COREBANK_AML_USER_PASSWORD=." .env || echo "COREBANK_AML_USER_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^COREBANK_ITGC_USER_PASSWORD=." .env || echo "COREBANK_ITGC_USER_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^COREBANK_INFOSEC_USER_PASSWORD=." .env || echo "COREBANK_INFOSEC_USER_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^TRANSFER_SERVICE_CLIENT_SECRET=." .env || echo "TRANSFER_SERVICE_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^OPEN_BANKING_SERVICE_CLIENT_SECRET=." .env || echo "OPEN_BANKING_SERVICE_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^DEMO_TPP_CLIENT_SECRET=." .env || echo "DEMO_TPP_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^AUDIT_SERVICE_CLIENT_SECRET=." .env || echo "AUDIT_SERVICE_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^ITGC_CONTROLS_CLIENT_SECRET=." .env || echo "ITGC_CONTROLS_CLIENT_SECRET=$(openssl rand -hex 24)" >> .env
grep -q "^GRAFANA_ADMIN_PASSWORD=." .env || echo "GRAFANA_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_ADMIN_PASSWORD=." .env || echo "KAFKA_ADMIN_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_ACCOUNT_SERVICE_PASSWORD=." .env || echo "KAFKA_ACCOUNT_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_TRANSFER_SERVICE_PASSWORD=." .env || echo "KAFKA_TRANSFER_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_AUDIT_SERVICE_PASSWORD=." .env || echo "KAFKA_AUDIT_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_NOTIFICATION_SERVICE_PASSWORD=." .env || echo "KAFKA_NOTIFICATION_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_OPEN_BANKING_SERVICE_PASSWORD=." .env || echo "KAFKA_OPEN_BANKING_SERVICE_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_AML_MONITOR_PASSWORD=." .env || echo "KAFKA_AML_MONITOR_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_ITGC_CONTROLS_PASSWORD=." .env || echo "KAFKA_ITGC_CONTROLS_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_GATEWAY_PASSWORD=." .env || echo "KAFKA_GATEWAY_PASSWORD=$(openssl rand -hex 24)" >> .env
grep -q "^KAFKA_SYNTHETIC_GENERATOR_PASSWORD=." .env || echo "KAFKA_SYNTHETIC_GENERATOR_PASSWORD=$(openssl rand -hex 24)" >> .env
```

Eklenen satırlar `.env.example`'dan kopyalanan boş satırların önüne geçer. Her servisin kendi veritabanı rolü ve
parolası, hiçbir servisin kullanmadığı PostgreSQL yöneticisinin de ayrı bir parolası vardır (ADR-0029);
`scripts/update-env.sh` yeni bir `.env`'de hiçbir şey yapmaz, ADR-0029'dan önceki bir `.env`'i taşır (bkz. [`git pull`
sonrası güncelleme](#git-pull-sonrası-güncelleme)). Anahtarları saklayın: kaybolan bir anahtarla şifrelenmiş veri bir
daha okunamaz (ADR-0014). Sonra her şeyi tek komutla başlatın:

```bash
docker compose up -d --build --wait
```

Bu komut servisleri (P1'in altı servisi ve P4'ün aml-monitor ile itgc-controls servisleri) kaynaktan derler
ve onları PostgreSQL 18, Redis 8 (TLS, ACL), Kafka 4 (KRaft), sürümlü topic'ler,
Keycloak 26, geliştirme sertifikaları, Prometheus, Grafana, Jaeger ve yönetim paneliyle birlikte başlatır; hepsi
sağlıklı olunca döner. Servisler Docker içinde kök `Dockerfile` ile derlenir (ADR-0024); ilk derleme Maven
bağımlılıklarını bir derleme önbelleğine indirir ve birkaç dakika sürer, sonrakiler önbelleği kullanır. Her servis
`.env`'den yalnız kendi anahtar ve parolalarını alır; compose, bir servisi çağıranları başlatmadan önce onun hazır
olmasını bekler. [Demo](#demo) buradan itibaren sistemi adım adım gezdirir.

| Açılacak | Adres | Giriş |
| --- | --- | --- |
| Yönetim paneli (personel) | <http://localhost:4200> | `checker1`, `reverser1`, `accountadmin1`, `auditor1` ve `COREBANK_DEMO_USER_PASSWORD`; AML personeli `amlanalyst1`, `amlsupervisor1` ve `COREBANK_AML_USER_PASSWORD`; kontrol gözden geçirenler `itgcreviewer1`, `itgcreviewer2` ve `COREBANK_ITGC_USER_PASSWORD`; bilgi güvenliği `infosecofficer1`, `infosecofficer2` ve `COREBANK_INFOSEC_USER_PASSWORD` |
| Gateway (istemcilerin API'si) | <http://localhost:8083> | bir demo kullanıcısının token'ı ([docs/inside-the-setup.md](docs/inside-the-setup.md) içinde Identity, İngilizce) |
| AML API'si (`/api/v1/aml`, gateway üzerinden) | <http://localhost:8083> | `amlanalyst1`, `amlanalyst2` ya da `amlsupervisor1`'in `COREBANK_AML_USER_PASSWORD` ile alınan token'ı |
| ITGC API'si (`/api/v1/itgc`, gateway üzerinden) | <http://localhost:8083> | `itgcreviewer1` ya da `itgcreviewer2`'nin `COREBANK_ITGC_USER_PASSWORD` ile alınan token'ı ya da `auditor1`'in token'ı; erişim gözden geçirmeleri için ayrıca `infosecofficer1` ya da `infosecofficer2`'nin `COREBANK_INFOSEC_USER_PASSWORD` ile alınan token'ı |
| Keycloak yönetim konsolu | <http://localhost:8180> | `admin` ve `KEYCLOAK_ADMIN_PASSWORD` (master realm) |
| Grafana | <http://localhost:3000> | `admin` ve `GRAFANA_ADMIN_PASSWORD` |
| Prometheus (alarm kuralları Alerts altında) | <http://localhost:9095> | - |
| Jaeger (izler) | <http://localhost:16686> | - |

Parolalar `.env`'dedir: `grep '^COREBANK_DEMO_USER_PASSWORD=.' .env | tail -n 1 | cut -d= -f2-` demo kullanıcılarınınkini
yazar.

### `git pull` sonrası güncelleme

```bash
scripts/update-stack.sh --with-env
```

`--with-env` ile betik önce, tek başına da çalıştırılabilen `scripts/update-env.sh`'ı çalıştırır. O, bütün servislerin
PostgreSQL'in tek kullanıcısını kullandığı ADR-0029 öncesi bir `.env`'i servis başına role taşır: yönetici anahtarları
o kullanıcının adını ve parolasını, her `*_DB_USERNAME` ve `*_DB_PASSWORD` de servisin rolünü ve yeni bir rastgele
parolayı alır. Değeri olmayan `AML_PII_KEYS`, `AML_IBAN_INDEX_KEY` (ADR-0030), `ITGC_PII_KEYS`
(ADR-0034) ve `AUDIT_SUBJECT_INDEX_KEY` (ADR-0039) anahtarlarına rastgele anahtar,
`COREBANK_AML_USER_PASSWORD` (ADR-0028), `COREBANK_ITGC_USER_PASSWORD`, `COREBANK_INFOSEC_USER_PASSWORD`, `ITGC_CONTROLS_CLIENT_SECRET`,
`KAFKA_ITGC_CONTROLS_PASSWORD` (ADR-0033), `AUDIT_SERVICE_CLIENT_SECRET` (ADR-0035) ve `KAFKA_GATEWAY_PASSWORD` (ADR-0036) anahtarlarına rastgele parola verir, değeri olan bir anahtarı asla değiştirmez. `.env`'i
yerinde değiştirir (deponun dışında bir kopyasını saklayın), hiçbir parolayı ya da anahtarı yazmaz ve `.env`
değişiklik gerektirmiyorsa hiçbir şey yapmaz. Ardından `postgres-databases` rolleri oluşturur ve her birine kendi
veritabanını, bütün satırlarıyla devreder.

Betik ardından çalışan sistemi günceller ve veri volume'lerini korur: değişeni eski konteynerler çalışırken derler,
onları durdurur ve her birini bu sürümün imaj ve ayarlarıyla yeniden oluşturur. Durdurma ayrı bir adımdır, çünkü
aml-monitor'ün tespiti çalışırken Kafka durmamalıdır (ADR-0028); tek başına `docker compose up --force-recreate` tam
olarak bunu yapardı. Yeniden oluşturma gereklidir: Docker Compose 2.38 servislerin imajlarını yeniden derledi ama
konteynerlerini eski imajlarla çalışır bıraktı, yani eski kod çalıştı (Compose 5.8 onları yeniden oluşturdu). Kafka,
Redis ve Keycloak, deponun script'lerini ve realm'ini içeren küçük imajlarla çalışır (`infra/kafka`, `infra/redis`,
`infra/keycloak`); yani değişen bir script ya da realm yeni imajın parçasıdır (ADR-0024). Prometheus, Grafana ve
blackbox exporter ayarlarını başlarken `infra/`'dan okur. Kafka'nın olayları, tüketici offset'leri ve dead letter'ları
bir volume'dedir (ADR-0025); tespitin durumuyla birlikte güncellemeden sonra da kalırlar. CI'daki "Compose upgrade
test" önceki sürümü demo verisiyle başlatır, bu komutu üzerinde çalıştırır ve her konteynerin az önce derlenen imajı
çalıştırdığını, Kafka'nın hiçbir şey kaybetmediğini ve güncellemeden önce başlayan bir örüntünün hâlâ alarm ürettiğini
denetler.

### Durdurma ve temizleme

```bash
docker compose stop        # her şeyi durdurur; `docker compose up -d --wait --no-recreate` verisiyle yeniden başlatır
```

```bash
docker compose down        # konteynerleri ve ağları kaldırır, veri volume'lerini korur
```

```bash
docker compose down -v     # volume'leri de siler: veritabanları, Kafka'nın olayları, Prometheus'un ve Grafana'nın verisi
```

Keycloak hiçbir şeyi volume'de tutmaz ve her başlangıçta realm'ini yeniden içe aktarır. Kafka'nın volume'ü
veritabanlarına aittir: ya ikisini de silin ya hiçbirini. O olmadan `kafka-init` topic'leri yeniden oluşturur,
aml-monitor da yaptırım beyaz listesini veritabanından yeniden duyurur (ADR-0031), ama kimsenin okumadığı olaylar gider.
Geliştirme sertifikaları
yenilenene ya da silinene kadar `infra/tls/generated/`'da kalır.

### Kubernetes üzerinde (kind)

Aynı imajlar, `infra/k8s/`'teki Kustomize manifestleriyle yerel bir [kind](https://kind.sigs.k8s.io/) kümesinde de
çalışır (ADR-0027): servisler kısıtlı Pod Security Standard altında, salt okunur kök dosya sistemleriyle, yönetim
portlarında problarla, istek ve limitlerle ve servislere yalnız gateway'in ulaşmasına izin veren ağ politikalarıyla.
`kind`, `kubectl` ve aynı `.env` gerekir. kind gateway'i ve Keycloak'u compose'un kullandığı portlarda yayınlar, bu
yüzden önce compose yığınını durdurun:

```bash
docker compose stop
```

```bash
./scripts/kind-up.sh
```

Script `corebank-lite` kümesini oluşturur, imajları derleyip yükler, Secret'ları `.env`'den oluşturur (hiçbir şey
dosyaya yazılmaz) ve her şey hazır olana kadar bekler; ilk seferde yaklaşık beş ila on dakika. Bir değişiklikten sonra
yeniden çalıştırın. Gateway `http://localhost:8083`'te, Keycloak `http://localhost:8180`'de yanıt verir; yani Demo'nun
komutları değişmeden çalışır. `kubectl -n corebank get pods` pod'ları gösterir; Prometheus'a
`kubectl -n corebank port-forward deploy/prometheus 9095:9090` ile ulaşılır. Kümeyi veritabanlarıyla birlikte kaldırıp
compose yığınını yeniden başlatmak için:

```bash
kind delete cluster --name corebank-lite
```

```bash
docker compose up -d --wait --no-recreate
```

### Kurulumun içi

Kurulumun nasıl çalıştığı, ağları ve portlarından anahtarlara, sertifikalara, Kafka kullanıcılarına, izlemeye ve
iz sürmeye (tracing) kadar: [docs/inside-the-setup.md](docs/inside-the-setup.md) (İngilizce).

## Teknik kararlar

Mimari karar kayıtları (ADR) İngilizcedir; başlıklar burada Türkçe verilmiştir.

- [ADR-0001: Olay sözleşmeleri işlem izleme bileşeni için tasarlandı](docs/adr/0001-event-contracts-designed-for-transaction-monitoring.md)
- [ADR-0002: Defterin değiştirilemezliği uygulamada olduğu kadar veritabanında da zorlanır](docs/adr/0002-ledger-immutability-enforced-in-database.md)
- [ADR-0003: Fon hesaplarının (funding) bakiyeleri defterden türetilir; müşteri hesapları id sırasıyla satır kilidi alır](docs/adr/0003-hot-account-contention.md)
- [ADR-0004: transfer-service account-service'i gRPC ile çağırır; muhasebe kayıtları çağıranın seçtiği id üzerinden idempotent](docs/adr/0004-internal-posting-api-grpc.md)
- [ADR-0005: Uzak bir muhasebe kaydı boyunca havalenin yaşam döngüsü](docs/adr/0005-transfer-lifecycle-across-a-remote-posting.md)
- [ADR-0006: Redis'te idempotency anahtarları, ikinci koruma olarak veritabanı](docs/adr/0006-idempotency-keys-in-redis-and-the-database.md)
- [ADR-0007: Kafka'ya outbox aktarımı](docs/adr/0007-outbox-relay-to-kafka.md)
- [ADR-0008: Zamanlanmış işler ShedLock altında küme başına bir kez çalışır ve adlandırılmış sistem aktörü olarak davranır](docs/adr/0008-scheduled-jobs-shedlock-and-system-actors.md)
- [ADR-0009: Bir havale telafi edici bir muhasebe kaydıyla, en fazla bir kez ters kayda alınır](docs/adr/0009-compensating-reversal-posting.md)
- [ADR-0010: Olay tüketicileri olay id'sine göre tekilleştirir, atlamadan yeniden dener, yalnız geçersiz olayları dead-letter'a gönderir](docs/adr/0010-event-consumers-deduplication-retries-and-dead-letter-topics.md)
- [ADR-0011: Denetim izi, saklanan bir başı olan, yalnız eklenebilir bir hash zinciridir](docs/adr/0011-hash-chained-audit-trail.md)
- [ADR-0012: Kimlik Keycloak'tan gelir; aktör token'ın öznesidir, roller sabit ve ayrıdır](docs/adr/0012-identity-keycloak-roles-and-actor.md)
- [ADR-0013: İç gRPC API'si TLS ve transfer-service'in servis hesabı token'ını ister](docs/adr/0013-internal-grpc-authentication-and-tls.md)
- [ADR-0014: Kişisel veri alan başına şifrelenir, TCKN ayrıca anahtarlı bir kör indeks olarak tutulur](docs/adr/0014-pii-field-encryption-and-key-management.md)
- [ADR-0015: Tek bir API gateway önce token'ı denetler, sonra Redis'te kullanıcı başına istekleri sınırlar](docs/adr/0015-api-gateway-token-check-and-per-user-rate-limit.md)
- [ADR-0016: Bir havale yalnız sabit gerekçe kodlu bir maker-checker talebiyle ters kayda alınır](docs/adr/0016-transfer-reversal-maker-checker.md)
- [ADR-0017: CI bağımlılıkları tek işte çözer ve çevrimdışı derler](docs/adr/0017-ci-resolves-dependencies-once-and-builds-offline.md)
- [ADR-0018: Ayrı bir yönetim portunda metrikler, Prometheus kuralları ve Grafana](docs/adr/0018-metrics-on-a-separate-management-port.md)
- [ADR-0019: OpenTelemetry ile outbox'ı da kapsayan dağıtık iz sürme ve JSON loglar](docs/adr/0019-distributed-tracing-and-json-logs.md)
- [ADR-0020: Yönetim paneli personeli kendi public istemcisiyle, authorization code ve PKCE ile giriş yaptırır](docs/adr/0020-management-panel-login-pkce-staff-only.md)
- [ADR-0021: Denetim kayıtları görüntüleyicilere IBAN ve adlar maskeli listelenir, her okuma kaydedilir](docs/adr/0021-audit-records-api-masked-for-viewers.md)
- [ADR-0022: Panel, gateway'in yollarını ileten ve ayarlarını açılışta okuyan nginx ile sunulur](docs/adr/0022-panel-served-by-nginx-on-the-gateway-origin.md)
- [ADR-0023: Gece mutabakatı bakiyeleri defterle karşılaştırır ve her koşuyu kaydeder](docs/adr/0023-nightly-reconciliation-of-balances-and-ledger.md)
- [ADR-0024: Servisler docker compose'da çalışır, Docker içinde kaynaktan derlenir](docs/adr/0024-services-run-in-compose-built-from-source.md)
- [ADR-0025: Kafka yalnız TLS ve servis başına bir SCRAM kullanıcısı kabul eder](docs/adr/0025-kafka-tls-and-scram-users.md)
- [ADR-0026: Açık bankacılık rızaları kendi servislerinde](docs/adr/0026-open-banking-consents.md)
- [ADR-0027: Kustomize ile Kubernetes manifestleri, yerelde kind üzerinde](docs/adr/0027-kubernetes-manifests-for-kind.md)
- [ADR-0028: İşlem izleme ve BT genel kontrolleri Kafka'dan beslenen iki servistir ve P1 olmadan da çalışır](docs/adr/0028-transaction-monitoring-and-it-controls-architecture.md)
- [ADR-0029: Servis başına veritabanı rolü](docs/adr/0029-a-database-role-per-service.md)
- [ADR-0030: İşlem izlemede kişisel veri](docs/adr/0030-personal-data-in-transaction-monitoring.md)
- [ADR-0031: Yayıncıların biçimlerinde sentetik listelerle yaptırım taraması](docs/adr/0031-sanctions-screening.md)
- [ADR-0032: İkinci kişinin onayıyla alarm triyajı ve vakalar](docs/adr/0032-alert-triage-and-cases.md)
- [ADR-0033: Denetlediği sistemlerden bağımsız BT genel kontrolleri](docs/adr/0033-independent-it-general-controls.md)
- [ADR-0034: Özeti denetim izinde duran kanıt paketleri](docs/adr/0034-evidence-packs.md)
- [ADR-0035: Keycloak'un giriş ve yönetim olayları denetim izinde](docs/adr/0035-identity-events-in-the-audit-trail.md)
- [ADR-0036: 401 ya da 403 ile reddedilen istekler denetim izinde, hiçbir yanıt kaydını beklemez](docs/adr/0036-refused-requests-in-the-audit-trail.md)
- [ADR-0037: Personelin baktığı her şey gerekçesiyle kayıtlı, kaydı olmayan hiçbir şey gösterilmez](docs/adr/0037-staff-views-of-customer-data.md)
- [ADR-0038: Bir AML vakasına kimin baktığı kayıtlı, vaka kendisine atanmış analiste nedeni sorulmaz](docs/adr/0038-aml-views.md)
- [ADR-0039: Denetim kayıtları, yeniden kurulabilen bir dizinle neyle ilgili olduklarına göre bulunur](docs/adr/0039-audit-records-by-subject.md)

Kodda verilen, her biri bir testle güvence altına alınan diğer kararlar:

- **Para** bir değer nesnesidir (value object): `BigDecimal`, ölçek 2, `HALF_EVEN`, her zaman bir para birimiyle.
  `double`/`float` derlemeyi kırar (Checkstyle).
- **Çift taraflı defter:** her muhasebe kaydının toplamı sıfır olan en az iki satırı vardır. Domain dengesiz muhasebe kayıtlarını
  reddeder; ertelenmiş bir PostgreSQL kısıt tetikleyicisi, uygulama kodu atlansa bile onları commit anında reddeder.
  Defter satırları yalnız eklenebilir: UPDATE, DELETE ve TRUNCATE tetikleyicilerle reddedilir (ADR-0002).
- **Bakiyeler** hesap türüne bağlıdır (ADR-0003). Müşteri hesapları sıfırın altına inemeyen saklı bir bakiye tutar;
  muhasebe kayıtları onları hesap id sırasıyla kilitler (`SELECT ... FOR NO KEY UPDATE`), böylece eşzamanlı kayıtlar ne güncelleme
  kaybeder ne de kilitlenir (deadlock); `@Version` ikinci koruma olarak kalır. Bankanın fon hesapları (açılış
  mevduatlarının karşı tarafı) eksiye düşebilir ve hiç bakiye saklamaz: bakiye defterden türetilir, bu yüzden eşzamanlı
  hesap açılışları onların satırı için hiç yarışmaz.
- **İç muhasebe kaydı API'si (gRPC, ADR-0004):** transfer-service müşteri hesaplarını `LedgerService` üzerinden sorgular ve
  havalelerin muhasebe kaydını yapar. `PostTransfer` çağıranın muhasebe kaydı id'si üzerinden idempotent'tir (aynı isteğin tekrarı tek etki
  bırakır), eşzamanlı yeniden denemelerde de; yani bir zaman aşımı parayı iki kez taşımadan yeniden denenebilir. Hatalar
  `google.rpc.ErrorInfo` içinde sabit bir kod taşır. `ReverseTransfer` bir havalenin parasını telafi edici bir
  `REVERSAL` muhasebe kaydıyla geri taşır; kendi id'si üzerinden idempotent'tir ve havale başına en fazla bir kez olur
  (veritabanı zorlar, ADR-0009); transfer-service onu yalnız onaylanmış bir ters kayıt için çağırır (ADR-0016).
- **Ödeme başlatma API'si (gRPC, ADR-0026):** transfer-service'in `PaymentInitiationService`'i, müşterinin
  open-banking-service'te onayladığı bir ödemeyi sıradan bir havaleye dönüştürür: maker müşteridir, kanal
  `OPEN_BANKING`'dir, sahiplik, limitler ve maker-checker geçerlidir, ödeme id'si idempotency anahtarıdır. İki
  metoduna yalnız `PAYMENT_INITIATION` realm rolü ulaşır; bu role sahip bir token'ı havale HTTP API'si reddeder. Aracı
  servis havalede ve her havale olayında `initiatingClientId` olarak kaydedilir, böylece denetim izi onu maker'ın
  yanında gösterir. Müşteri API'si `OPEN_BANKING` kanalını reddeder (400 `CHANNEL_NOT_ALLOWED`).
- **Transactional outbox ve aktarım (ADR-0007):** transactional outbox, olayların iş değişikliğiyle aynı veritabanı
  işleminde (transaction) bir tabloya yazılmasıdır (hesapla birlikte `AccountOpened`, havaleyle birlikte havale
  olayları). İki servisin her örneği, outbox satırlarını ekleme sırasıyla `FOR UPDATE SKIP LOCKED` ile alan ve en az
  bir kez yayınlayan bir aktarıcı (relay) çalıştırır; bir bölümleme anahtarının olayları, birden çok örnekte bile
  birbirini asla geçmez ve Kafka kesintisi sırasında yazılan olaylar Kafka dönünce sırayla yayınlanır. Yayınlanmış
  satırlar 7 gün sonra silinir. Yükler (payload) başarısız bir gönderimde bile asla bir loga düşmez.
- **Havale durum makinesi:** CREATED -> PENDING_APPROVAL (onay eşiğinin üstünde) -> APPROVED -> POSTED; hata yolları
  FAILED ve REVERSED. `TransferStatus`'taki tek bir tablo izin verilen her adımı tanımlar; başka her adım
  `InvalidStateTransitionException` fırlatır ve bir test 36 durum çiftinin hepsini kapsar.
- **Maker-checker:** bir havale yalnız tutarı onay eşiğinden **kesinlikle büyükse** bir checker ister; eşiğe eşit bir
  tutar kendiliğinden onaylanır ve checker'ı yoktur (olaylarda `checkerUserId` null). Maker ne onaylayabilir ne
  reddedebilir; bir ret FAILED/`REJECTED_BY_CHECKER` olur. Onay, talebin İstanbul iş günü içinde olmalıdır; sonra havale
  süresi dolar (FAILED/`APPROVAL_EXPIRED`): ya biri üzerinde işlem yapınca ya da ertesi gün 00:05'te yalnız bir örnekte
  (ShedLock) çalışan ve `system:approval-expiry` sistem aktörü olarak yayınlanan bir işle (ADR-0008).
- **Para birimi başına limitler:** onay eşiği, tek işlem limiti ve günlük limit yapılandırmadan gelir ve
  eşik <= tek <= günlük koşulunu sağlamalıdır (başlangıçta denetlenir). Günlük toplam Europe/Istanbul iş günü başına
  sayılır, kaynak hesap başına atomik olarak ayrılır ve yalnız bir havale başarısız olursa geri verilir (ADR-0005).
- **Idempotency (ADR-0006):** iki katman. Redis her anahtarı bir istek parmak iziyle, bir sahip token'ıyla ve saklanan
  yanıtla 24 saat tutar (çalışan bir istek onu en fazla 60 sn tutar); yanıtı yalnız sahip saklayabilir ya da anahtarı
  bırakabilir, bu Lua'da atomik olarak denetlenir. Anahtar adları ve parmak izleri HMAC'tir, parmak izi ve yanıt
  şifrelenir ve anahtarlarına bağlanır; Redis yalnız adlandırılmış ACL kullanıcılarıyla TLS konuşur. Anahtar yalnız
  hiçbir şey commit edilmemiş bir 5xx'ten sonra bırakılır; sonucu bilinmeyen bir muhasebe kaydı için verilen 202 saklanır,
  çünkü ikinci bir havale oluşturan bir yeniden deneme iki kez ödeyebilirdi. Veritabanı ikinci korumadır:
  `(maker_user_id, idempotency_key)` tekildir, yani Redis atlansa bile aynı anahtarlı ikinci bir havale reddedilir.
  Redis çökerse yanıt 503'tür (fail closed).
- **Muhasebe kaydı sonuçları (ADR-0005):** havale account-service çağrılmadan önce kaydedilir ve çağrıdan sonra güncellenir,
  asla tek bir işlem (transaction) içinde değil. Bir havaleyi yalnız kesin bir ret başarısız kılar; bilinmeyen bir
  sonuç (zaman aşımı, iç hata, 5 sn'lik bütçenin dolması) onu HTTP 202 ile APPROVED bırakır, çünkü başarısız saymak
  müşterinin iki kez ödemesine yol açabilirdi. Bir kurtarma işi bu havalelerin muhasebe kaydını aynı id'yle, onaydan 30 sn sonra
  ve ardından büyüyen aralıklarla (1 dk'dan 1 saate kadar) yeniden yapar; 10 bilinmeyen sonuçtan sonra havale
  `RECOVERY_EXHAUSTED` olarak inceleme kuyruğuna gider.
- **Ters kayıtlar (ADR-0016):** yalnız POSTED bir havale, muhasebe kaydından itibaren 30 gün içinde, tam tutarıyla ve asla iki
  kez değil. `TRANSFER_REVERSE` yetkili bir kullanıcı beş gerekçe kodundan biriyle ister (serbest metin yok); ne
  talep eden ne de havalenin checker'ı olan, `TRANSFER_APPROVE` yetkili bir checker onaylar ya da reddeder. Havale
  başına aynı anda bir ters kayıt bekleyebilir ya da onaylanmış olabilir (kısmi tekil indeks); bir retten sonra yenisi
  istenebilir. Onay, ters kayıt id'sini muhasebe kaydı id'si olarak kullanan telafi edici muhasebe kaydını yapar: POSTED havaleyi ters
  kayda alır, kesin bir ret (örneğin `INSUFFICIENT_FUNDS`) ters kaydı reddeder, bilinmeyen bir sonuç 202 döner ve
  kurtarma işi onun muhasebe kaydını aynı id'yle yeniden yapar. Günlük limit geri verilmez. Dört olay (`TransferReversalRequested`,
  `...Approved`, `...Rejected`, `TransferReversed`) iki maker-checker çiftini de taşır.
- **Denetim izi (ADR-0010, ADR-0011):** audit-service her katalog topic'ini `corebank.audit-service.audit-trail`
  olarak tüketir ve her olayı, mesajı yayınlandığı gibi, bir SHA-256 hash zincirine bir kez kaydeder
  (`processed_events`). Mesaj şifreli saklanır ve hash şifreli metni kapsar, yani zincir hiçbir anahtar olmadan
  doğrulanır (ADR-0014). Eklemeler kilitli tek bir zincir başında sırayla yapılır, tetikleyiciler UPDATE, DELETE ve
  TRUNCATE'i reddeder ve `GET /audit/verify` ilk değişmiş, eksik ya da kesilmiş denetim kaydını bildirir. Geçersiz olaylar bir
  ERROR satırıyla (olay id'si, topic, hata türü) `banking.dlt.audit-service`'e gider. Dead-letter topic, işlenemeyen
  olayların bekletildiği ayrı bir topic'tir. Veritabanı hataları sınırsız yeniden denenir, yani hiçbir şey sessizce
  atlanmaz. Denetçiler izde hesap, transfer, müşteri, uyarı, vaka ya da beyaz liste girişine göre arama yapabilir,
  örneğin bir vakaya kimin baktığını bulabilir; bunun için kullanılan dizin yalnız anahtarlı hash tutar ve zincire
  karşı denetlenir (ADR-0039).
- **Gece mutabakatı (ADR-0023):** İstanbul saatiyle 02:00'de, ShedLock altında tek bir örnekte, account-service her
  müşteri hesabının saklı bakiyesini defter satırlarının toplamıyla karşılaştırır ve defteri para birimi ve muhasebe kaydı
  başına toplar; hepsi tek bir repeatable-read anlık görüntüsünde, böylece o sırada yapılan muhasebe kayıtları asla fark olarak
  bildirilmez. Her koşu bir kez, yalnız eklenebilir olarak, her farkla birlikte hesap id'si, para birimi ya da muhasebe kaydı
  id'sine göre kaydedilir; hiçbir şey kendiliğinden düzeltilmez. Son koşu bir fark bulduğu sürece
  `CorebankLedgerImbalance` çalar. Denetçiler koşuları gateway üzerinden `/ops/reconciliation-runs` adresinde okur.
- **Bildirimler (ADR-0010, ADR-0016):** notification-service sonuçlanan, başarısız ve ters kayda alınan havale
  topic'lerini `corebank.notification-service.transfer-notifications` olarak tüketir. Sonuçlanan bir havale göndereni
  (e-posta ve SMS) ve alıcıyı (e-posta), başarısız olan yalnız göndereni bilgilendirir; ters kayda alınan bir havale
  gönderene paranın geri geldiğini (e-posta), alıcıya da geri alındığını (e-posta ve SMS) bildirir, asla neden ya da
  kimin tarafından olduğunu değil. Mesaj başına kanallar yapılandırmadır. Metinler maskeli IBAN'ları (son dört hane),
  tutarı ve havale id'sini gösterir, asla bir adı değil. Adresler sentetik ve ulaşılamazdır (`.invalid`, `+999`),
  göndericiler yalnız log yazar ve `notification` tablosu hiçbir adres ya da metin tutmaz. Yeniden teslim edilen bir
  olay bir kez bildirilir; geçersiz olaylar `banking.dlt.notification-service`'e gider.
- **Katmanlama** (`api -> application -> domain`, altyapı port'ların arkasında) ArchUnit ile zorlanır.

## Testler ve kalite

`./mvnw verify`, `frontend/panel`'de npm ile çalışan panel denetimleri dışında aşağıdakilerin hepsini çalıştırır. Her
ihlal derlemeyi kırar; yerelde de CI'da da.

| Kapı | Araç |
| --- | --- |
| Stil, adlandırma, sihirli sayı yok, kayan noktalı para yok | Checkstyle |
| Kod kokuları, kopyala-yapıştır tespiti | PMD, CPD |
| Hata kalıpları | SpotBugs |
| Birim ve dilim (slice) testleri | JUnit 5, AssertJ, Mockito, Spring `@WebMvcTest` |
| Gerçek PostgreSQL, Redis ve Kafka'ya karşı entegrasyon testleri | Testcontainers |
| Katman kuralları | ArchUnit |
| Olay sözleşmesine uygunluk | Outbox yükünün JSON Schema doğrulaması |
| En az %80 satır kapsamı | JaCoCo |
| Gizli bilgiler | gitleaks (pre-commit hook ve CI) |
| Prometheus yapılandırması, alarm kuralları ve birim testleri | promtool (CI işi "Monitoring rules") |
| Belgeler yalnız var olan yapılandırmayı anar; `.env` komutları bir anahtarı yalnız yoksa ekler | `scripts/check-documented-env-names.sh` (CI işi "Documentation checks") |
| README.md ve README.tr.md aynı başlık yapısına sahiptir | `scripts/check-readme-translation.sh` (CI işi "Documentation checks") |
| Servislerin compose'daki ve e2e'deki imajları aynı çalışma zamanı satırlarına sahiptir | `scripts/check-service-images.sh` (CI işi "Documentation checks", ADR-0024) |
| Bütün sistem tek komutla başlar; servislere yalnız gateway ulaşır | `scripts/compose-smoke.sh` (CI işi "Compose smoke test", ADR-0015, ADR-0024) |
| Kabuk script'leri | ShellCheck (CI işi "Documentation checks") |
| Panel: biçim, birim testleri, üretim derlemesi, çalışma zamanı bağımlılık denetimi, imaj duman testi | Prettier, Vitest, `npm audit`, `scripts/smoke-test.sh` (CI işi "Panel (Angular)") |
| Servislerin ve panelin hataları, açıkları, kod kokuları, tekrarı ve kapsamı; "Sonar way" kalite kapısıyla | SonarCloud (CI işi "SonarCloud analysis") |

**SonarCloud** ([proje sayfası](https://sonarcloud.io/summary/new_code?id=EgeOzdemirr_corebank-lite)) her pull
request'i ve main'e her push'u derleme ve panel işlerinden sonra, onların kapsam raporlarıyla (servisler için JaCoCo,
panel için Vitest'in lcov'u) analiz eder. Kırmızı bir kalite kapısı CI'ı kırar. Kapı yeni kodu değerlendirir; yaklaşık
%10'luk genel tekrar, servislerin paylaşmak yerine kopyaladığı sınıflardan gelir; bu bilinçlidir ve analizden
gizlenmez (ADR-0001, 2026-12-08 eki). Analiz `SONAR_TOKEN` depo gizli bilgisini ister ve yalnız CI'da çalışır.

CI'da yalnız "Resolve dependencies" işi Maven Central'dan indirir, o da yalnız bir pom değiştiğinde; derleme ve uçtan
uca işler Maven'ı önbelleğinden çevrimdışı çalıştırır, böylece Maven Central'ın hız sınırına takılmazlar (ADR-0017).

**Uçtan uca testler** (`e2e-tests`, yalnız `-Pe2e` ile; CI onları üç paralel işte çalıştırır; işlem izlemeninkiler ve
erişim haklarıyla BT kontrollerininkiler birer ayrı iştedir) her servisin imajını jar'ından ve `Dockerfile`'ından derler (Temurin 21 JRE, root olmayan UID 10001,
OpenShift uyumlu) ve bütün sistemi PostgreSQL, Redis, Kafka, Keycloak ve Jaeger ile çalıştırır. Her istek, bir
istemcininki gibi, varsayılan limitleriyle gateway'den geçer; yalnız istek sınırı testi küçük kovalı ikinci bir
gateway kullanır. Tarayıcı testleri ayrıca panelin imajını derler ve Playwright'ı çalıştırır (`e2e-tests/browser`,
imaj `mcr.microsoft.com/playwright`; sürümü `package.json`'daki `@playwright/test` ile aynı olmalıdır):

```bash
./mvnw -Pe2e -pl e2e-tests -am verify -DskipTests   # servislerin kendi testlerini atlar, uçtan uca olanları değil
./mvnw -Pe2e -pl e2e-tests -am verify -DskipTests -Dgroups=aml   # yalnız işlem izlemenin testleri
./mvnw -Pe2e -pl e2e-tests -am verify -DskipTests -Dgroups=controls   # yalnız erişim hakları ve BT kontrolleri
```

- Sonuçlanan bir havale: tek bir geçerli denetim zincirinde beş olay, üç bildirim, taşınmış bakiyeler.
- Bakiyesi yetmeyen bir havale: `INSUFFICIENT_FUNDS` ile `FAILED`, denetlenmiş, yalnız gönderen bilgilendirilmiş.
- Veritabanında değiştirilmiş bir denetim kaydı: `/audit/verify` o kayıtta `BROKEN` yanıtı verir.
- Hiçbir servis ya da gateway logu, testlerin gönderdiği bir adı, TCKN'yi ya da IBAN'ı içermez.
- Servislerin önünde gateway: realm token'ları onun üzerinden üç servise de ulaşır, token'sız istek 401 alır, limiti
  aşan kullanıcı 429 alır. Doğrudan çağrılan bir servis token'sız bir isteği yine reddeder.
- Roller: bir token'ın öznesi denetim izindeki aktördür; bir müşteri başka bir müşterinin hesabından para çekemez ya
  da kendi havalesini onaylayamaz.
- Ters kayıtlar: ikinci bir checker onaylayınca para geri taşınır ve havale `REVERSED` olur; reddedilince havale
  `POSTED` kalır ve yeni bir talep kabul edilir. İki hesap sahibi de ters kayıttan haberdar edilir. Müşteri, olmayan bir
  ters kaydın 404'ünü alır, asla gerekçe kodunu değil; talep eden ve havalenin checker'ı ona karar veremez.
- Çöküş sonrası kurtarma: account-service dondurulur, bu yüzden onay 202 `APPROVED` döner; transfer-service öldürülüp
  yeniden başlatılır, kurtarma işi havalenin muhasebe kaydını yapar ve para tam olarak bir kez taşınır.
- Bir alarmın karara giden yolu: listedeki bir ada yapılan ödeme, kimsenin reddedemeyeceği bir alarm üretir; bir analist
  onu vakaya dönüştürür, tarafları gerekçeyle açar ve kapanışı önerir; onay, müşterinin karar verilmemiş başka bir
  alarmı varken reddedilir, sonra bir yönetici tarafından verilir. Her adım, onu atan kişiyle denetim izindedir.
- Tarayıcıda panel: bir checker bir havaleyi onaylar; bir analist bir alarmı vaka olarak işler, bir yönetici kapatır.
- İz sürme: bir havale Jaeger'de tek bir izdir; gateway, transfer-service, account-service'e gRPC muhasebe kaydı çağrısı ve
  audit-service ile notification-service'teki tüketiciler boyunca; hiçbir span bir ad ya da IBAN tutmaz.
- Metrikler: her yönetim portu kişisel veri olmadan sağlık ve Prometheus metrikleri sunar ve bir alarm kuralının
  okuduğu her uygulama metriğini bir servis yayınlar.
- Tarayıcıda panel: bir checker PKCE ile girer ve onay kuyruğundan bir havaleyi onaylar; her gateway çağrısı token'ı
  taşır, cookie taşımaz ve tarayıcının depolamasında hiçbir şey kalmaz.
- Açık bankacılık: bir üçüncü tarafın rızasını müşterisi onaylar; hesap bilgisi rızaya uyar; müşterinin onayladığı
  bir ödeme `OPEN_BANKING` kanalında bir havaleye dönüşür ve alıcı bilgisi silinir.
- Kafka: yalnız TLS ve servislerin SCRAM kullanıcıları girebilir, her biri yalnız kendi topic'lerine (ACL'ler);
  Kafka'nın reddettiği bir tüketici yeniden denemeyi sürdürür ve yeniden kabul edilince kaçırdığı her olayı kaydeder.
- Mutabakat: havalelerden sonraki bir koşu hiçbir dengesizlik bulmaz ve gateway üzerinden listelenir.

Güncel sayılar (P1 sonu, main'de CI, 2026-12-13; entegrasyon testleri Testcontainers'a karşı çalışır):

| Modül | Testler | Satır kapsamı | Dal kapsamı |
| --- | --- | --- | --- |
| contracts | 82 | %100 | yok |
| libs/crypto | 37 | %93,9 | %100 |
| libs/outbox | 9 birim + 15 entegrasyon | %95,8 | %78,9 |
| libs/jobs | 11 | %100 | %94,4 |
| libs/consumers | 10 | %100 | %71,4 |
| libs/security | 27 | %98,2 | %81,2 |
| gateway | 31 birim + 53 entegrasyon | %97,5 | %95,5 |
| account-service | 287 birim + 104 entegrasyon | %99,6 | %92,5 |
| transfer-service | 484 birim + 173 entegrasyon | %97,7 | %86,6 |
| audit-service | 150 birim + 33 entegrasyon | %99,1 | %93,0 |
| notification-service | 70 birim + 18 entegrasyon | %100 | %93,6 |
| open-banking-service | 178 birim + 41 entegrasyon | %98,2 | %82,6 |
| e2e-tests | 17 sınıfta 111 uçtan uca | yok | yok |

### Performans

`scripts/load-test.sh`, gateway üzerinden havalelerin k6 yük testini kendine ait bir compose projesinde
(`corebank-perf`, kendi volume'leri ve portları) çalıştırır; ardından paranın korunduğunu ve yükten sonraki bir
mutabakat koşusunun hiçbir dengesizlik bulmadığını denetler. Yöntem, makine ve sayıların tamamı:
[docs/performance.md](docs/performance.md) (İngilizce).

| Koşu (MacBook Pro M4 Pro, 14 CPU ve 7,7 GiB ayrılmış Docker; 1 dk ısınma hariç, 5 dk ölçüm) | Havale p95 | Bakiye okuma p95 | Başarısız | Dengesizlik |
| --- | --- | --- | --- | --- |
| A: 40 iterasyon/sn, 50 müşteri, gateway'in bütün limitleri yapılandırıldığı gibi | 11,3 ms | 4,3 ms | 0 | 0 |
| B: 120 iterasyon/sn, 50 müşteri, istemci adresi başına limit yalnız test projesinde 1000/sn'ye yükseltildi | 9,0 ms | 3,6 ms | 0 | 0 |

Kullanıcı başına limitler hiç değiştirilmedi; yük bunun yerine 50 müşteriye dağıtıldı. B koşusu istemci adresi başına
daha yüksek limit ister, çünkü her k6 isteği tek bir konteynerden gelir. Denetim izi iki koşuda da yetişti; bir
birikim üzerinde ölçülen tavanı saniyede yaklaşık 2 300 denetim kaydıdır.

## P1 durumu

P1, mini çekirdek bankacılık sistemi, tamamlandı (2026-12-13). Kabul ölçütleri ve kanıtları:

| Ölçüt | Kanıt |
| --- | --- |
| Bütün sistem tek komutla başlar | `docker compose up -d --build --wait` ([Çalıştırma](#çalıştırma)); CI'da [`scripts/compose-smoke.sh`](scripts/compose-smoke.sh) denetler (ADR-0024) |
| %80'in üstünde satır kapsamı, SonarCloud kalite kapısı yeşil | `./mvnw verify` içindeki JaCoCo kapısı ve yukarıdaki tablo; en üstteki kalite kapısı rozeti |
| k6 yükü altında bakiye tutarsızlığı yok, p95 yayınlandı | [Performans](#performans) ve [docs/performance.md](docs/performance.md) (İngilizce): 0 dengesizlik, para korundu |
| transfer-service bir havalenin ortasında ölür, sistem tutarlı biter | [`RecoveryAfterRestartE2EIT`](e2e-tests/src/test/java/io/github/egeozdemirr/corebank/e2e/RecoveryAfterRestartE2EIT.java): para tam olarak bir kez taşınır |
| `/audit/verify` yeşildir ve bir denetim kaydı elle değiştirilince kırmızıdır | [`AuditChainTamperIT`](services/audit-service/src/test/java/io/github/egeozdemirr/corebank/audit/AuditChainTamperIT.java) ve [`TransferAuditNotificationE2EIT`](e2e-tests/src/test/java/io/github/egeozdemirr/corebank/e2e/TransferAuditNotificationE2EIT.java) |

İşlem izleme bileşeninin (P4) P1'den neye ihtiyaç duyduğu, aldığı topic'ler, roller ve erişim ve açık kalanlar:
[docs/p4-handover.md](docs/p4-handover.md) (İngilizce).

## P4 durumu

P4, işlem izleme ve BT genel kontrolleri, 2026-12-17'de başladı ve P1'in üretici servislerini değiştirmeden onun
üzerine kuruluyor ([ADR-0028](docs/adr/0028-transaction-monitoring-and-it-controls-architecture.md), İngilizce).
Kabul ölçütleri:

| Ölçüt | Durum |
| --- | --- |
| Her kuralın etiketli sentetik veriyle ölçülen isabet (precision) ve yakalama (recall) oranı burada bir tabloda | sürüyor: R01-R06 her derlemede ölçülüyor ([docs/aml-evaluation.md](docs/aml-evaluation.md), İngilizce); tablo P4 kapanırken buraya gelir |
| Bir alarmın detayı onu tetikleyen işlemleri ve kuralının sürümünü gösterir | karşılandı: panelin alarm sayfası ve `GET /api/v1/aml/alerts/{id}` ikisini de gösterir |
| Bilerek eklenen her görevler ayrılığı çakışmasını ve onaysız değişikliği kontroller bulur | açık |
| Bir kanıt paketinin özeti yeniden hesaplandığında eşleşir | karşılandı: [`scripts/verify-evidence-pack.sh`](scripts/verify-evidence-pack.sh) paketi denetim izindeki özetle karşılaştırır; her CI koşusunda kapanan bir vakada ve BT genel kontrollerinin denetim dönemi paketinde çalışır (ADR-0034) |

P4, P1 olmadan da sentetik trafikle kendi compose projesinde çalışır (`corebank-p4`; yukarıdaki yığının yanında ya da
onun yerine). Aynı `.env` ile:

```bash
scripts/p4-standalone.sh
```

Betik Kafka'yı, aml-monitor'ü ve itgc-controls'ü başlatır, sentetik üretecin bir çalışmasını kendi Kafka
kullanıcısıyla yayımlar (bu kullanıcı P1'in yığınında hiç yoktur) ve iki servis de her olayı okuyana kadar bekler.
Ardından dokuz BT genel kontrolünün her birinin P1 olmadan ne dediğini denetler: ITGC-APP-01 sentetik transferleri
değerlendirir; ITGC-APP-02 ve ITGC-DAT-01'in test edeceği bir şey yoktur (`NOTHING_TO_TEST`); diğer altısının kaynağı
yoktur (`SOURCE_UNAVAILABLE`) ve bu asla geçti sayılmaz. Keycloak, gateway ve panel bilerek dışarıda: yukarıdaki yığında
çalışıyor ve test ediliyorlar, burada yalnızca bellek ve süre harcarlardı. Bu yüzden burada giriş ve sayfa yoktur.
`docker compose -f docker-compose.p4.yml down -v` projeyi kaldırır.

### Kontrollerin COBIT 2019 ve BDDK eşlemesi (taslak)

> **Taslak, sahip gözden geçirmesi bekliyor.** Bir kontrolün hangi maddenin konusuna girdiğini söyler, corebank-lite'ın
> o maddeye uyduğunu değil: bu bir portföy projesi, banka değil.

Her madde 2026-12-26'da resmi metninden okundu; okunamayan bir madde "doğrulanmadı" diye yazılır. COBIT sütununda yalnız
hedef kodları var ve bizim yorumumuz, **ISACA'nın metniyle karşılaştırılmadı**. Her maddenin ne istediği, Resmî Gazete
sayılarıyla kaynaklar ve karşılanmadığı bilinen şartlar [docs/control-mapping.md](docs/control-mapping.md) içinde
(İngilizce).

| Kontrol | COBIT 2019 | Madde | Yürürlük | Karşılamadığı kısım |
| --- | --- | --- | --- | --- |
| ITGC-SOD-01, bir arada olmaması gereken roller | DSS05, DSS06 | [BSY] 11(1), 11(5); [İSEDES] 10(1) | BSY 2021-01-01; İSEDES 2014-07-11 | Yalnız Keycloak'taki rolleri yargılar; veritabanındaki ya da GitHub'daki yetkileri değil |
| ITGC-AR-01, her hesap ona ihtiyacı olan birine ait | APO07, DSS05 | [BSY] 11(6), 11(9), 11(10), 11(12), 11(14) | 2021-01-01 | 11(12): kilitli ya da devre dışı hesaplar ile süresi dolmuş ya da hiç dolmayan parolalar için rapor yok. 11(14): 60 gündür kullanılmayan hesapları bulur ama kapatmaz; kullanım profili (olağan dışı saat ya da bilgisayar) tutmaz. İK listesi sentetik |
| Erişim gözden geçirme kampanyası | DSS05 | [BSY] 11(6) | 2021-01-01 | Madde, varlık sahibinin yılda en az bir kez gözden geçirmesini istiyor; burada `ITGC_REVIEWER` yapıyor ve kampanyasız geçen bir yılı hiçbir şey bildirmiyor |
| ITGC-AR-02, ayrıcalıklı hesaplar | DSS05 | [BSY] 11(7) | 2021-01-01 | Her hesabın sahibine, gerekçesine ve yetkilerine bakar; maddenin ayrıca istediği ek giriş kontrollerine, uyarılara ve parola değişimine bakmaz |
| ITGC-CM-01, `main`'deki değişiklikler | BAI06, BAI07 | [BSY] 22(1), 22(9), 24(1), 24(2), 24(3) | 2021-01-01 | İkinci bir kişinin onayı yok (kabul edilmiş risk RA-2026-001). 22(9): canlı ortam yok, dolayısıyla öncesinde sahip onayı da yok. 24(2): Git her değişikliği sırası ve tarihiyle tutar, ama henüz yayımlanmış bir sürüm yok |
| ITGC-OPS-01, gece mutabakatı | DSS06 | [BSY] 12(1), 12(2), 23(1); [İSEDES] 15(2)(ç) | BSY 2021-01-01; İSEDES 2014-07-11 | Yalnız bakiyeleri defterle karşılaştırır; banka dışındaki bir kayıtla değil |
| ITGC-OPS-02, denetim izi bozulmamış | DSS05, DSS06 | [BSY] 13(6) | 2020-07-01 | Hash zincirini ve kayıtları konusuna göre bulan dizini (ADR-0039) test eder. Zincir veritabanının dışında bir yere sabitlenmiyor: tamamını yeniden yazan bir süper kullanıcı fark edilmez |
| ITGC-APP-01, havaleler ve ters kayıtlar | DSS06 | [BSY] 11(5), 23(1); [İSEDES] 15(2)(c) | BSY 2021-01-01; İSEDES 2014-07-11 | Bir havalenin ikinci kişi gerektirip gerektirmediği transfer-service'in kendi beyanı |
| ITGC-APP-02, kapanan AML vakaları | DSS06 | [BSY] 11(5); [Uyum] 8(2) | BSY 2021-01-01; Uyum 2009-03-01 | Vaka kapanışlarını kapsar, reddedilen alarmları değil |
| ITGC-DAT-01, zamanı gelince silinir, önce silinmez | APO14, DSS06 | [5549] 8(1); [Tedbirler] 46(1), 46(2) | 5549 2006-10-18; Tedbirler 2008-04-01 | Yalnız işlem izlemenin karar kayıtlarını kapsar. Kişisel veri mevzuatı (KVKK) eşlenmedi: metni bu tablo için okunmadı |
| Maker-checker | DSS06 | [BSY] 11(5), 23(1); [İSEDES] 15(2)(c) | BSY 2021-01-01; İSEDES 2014-07-11 | Onay eşiğine kadar olan havaleler ikinci kişi gerektirmez |
| Denetim izi (hash zinciri) | DSS05, DSS06 | [BSY] 13(1), 13(2), 13(3), 13(4), 13(6) | 2020-07-01 | Kayıtlarının sonu yok, yani 13(3)'ün beş yılı onlar için sağlanıyor. Girişler, reddedilen girişler ve yetki değişiklikleri (ADR-0035), 401 ya da 403 ile reddedilen istekler (ADR-0036), personelin account-service ve transfer-service'te görüntüledikleri (ADR-0037) ve AML personelinin görüntüledikleri de (ADR-0038) aralarında. **13(3) servisler üzerinden erişim için karşılanıyor, veritabanına doğrudan erişim için karşılanmıyor:** onu hiçbir şey kaydetmiyor. Mutabakat koşuları 13(3) kapsamında değil: hassas veri içermiyor (toplamlar ve farklar, bakiye yok, ADR-0023). **13(4) bugün uygulanmıyor:** madde bankanın dış kurumlara yaptığı sorguları düzenliyor ve corebank-lite dışarıya sorgu yapmıyor; bize gelen açık bankacılık okumaları 13(3) kapsamında |
| Alan şifreleme | APO13, DSS05 | [BSY] 9(2), 9(3) | 2021-01-01 | Anahtarların belirlenmiş bir geçerlilik süresi yok ve KMS ya da HSM'de değil `.env`'de duruyorlar; Kafka olayları şifresiz saklıyor ve kaplar arasındaki HTTP, PostgreSQL ve Redis bağlantılarında TLS yok |
| AML kuralları R01-R04 ve R06 | DSS06, MEA03 | [5549] 4(1); [Uyum] 15(3)(a)-(d); [Tedbirler] 18(1), 19(1), 27(1), 28(2) | 5549 2006-10-18; Uyum 2009-03-01; Tedbirler 2008-04-01 | MASAK'a hiçbir şey bildirilmiyor: bildirim taslağı simülasyon ve 28(2)'nin on iş gününü izleyen bir şey yok. Ülke riski, 15(3)(b), yok |
| Yaptırım taraması (R05) ve beyaz listesi | DSS06, MEA03 | [Uyum] 7(1); [6415] 5(1), 12(4); [7262] 3(1), 3(4) | Uyum 2025-02-25; 6415 2013-02-16; 7262 2020-12-31 | Listeler sentetik ve hiçbir varlık dondurulmuyor. Yanlış eşleşmelerin beyaz listesi hakkında bir madde bulunamadı |
| Kabul edilen riskler | APO12, MEA02 | [BSY] 32(2), 32(3) | 2021-01-01 | **Yazıldığı gibi karşılanmıyor:** 32(2) gecikmiş ya da uzatılmış bulguların denetim komitesine raporlanmasını istiyor, 32(3) bulgunun kapatılmasını iç kontrol ya da iç denetimin kararına bırakıyor. Burada riski repo sahibi bir PR ile kabul ediyor ve böyle bir komite yok |
| Kanıt paketleri | MEA02, MEA04 | [BSY] 30(3), 31(5) | 2021-01-01 | İstenen üç yıldan uzun saklanır (adlar ve gerekçeler 8 yıl). İmzalı değil: paketi, özetinin denetim izindeki kaydı kanıtlar |

BSY, BDDK'nın bankaların bilgi sistemleri yönetmeliği; İSEDES, iç sistemler yönetmeliği. Uyum ve Tedbirler, MASAK'ın uyum
programı ve tedbirler yönetmelikleri; 5549, 6415 ve 7262 bunların dayandığı kanunlar.

[BSY]: https://mevzuat.gov.tr/anasayfa/MevzuatFihristDetayIframe?MevzuatNo=34360&MevzuatTertip=5&MevzuatTur=7
[İSEDES]: https://mevzuat.gov.tr/anasayfa/MevzuatFihristDetayIframe?MevzuatNo=19864&MevzuatTertip=5&MevzuatTur=7
[Uyum]: https://mevzuat.gov.tr/anasayfa/MevzuatFihristDetayIframe?MevzuatNo=12426&MevzuatTertip=5&MevzuatTur=7
[Tedbirler]: https://mevzuat.gov.tr/anasayfa/MevzuatFihristDetayIframe?MevzuatNo=200713012&MevzuatTertip=5&MevzuatTur=21
[5549]: https://www.mevzuat.gov.tr/MevzuatMetin/1.5.5549.pdf
[6415]: https://www.mevzuat.gov.tr/MevzuatMetin/1.5.6415.pdf
[7262]: https://www.mevzuat.gov.tr/MevzuatMetin/1.5.7262.pdf

## Bilinen sınırlar ve sonraki adımlar

- account-service, transfer-service, audit-service, notification-service, open-banking-service ve gateway
  uygulandı; customer-service bir iskelettir ve kurulmaz (P1 dışında bırakıldı, bkz.
  [P4 devir notu](docs/p4-handover.md), İngilizce).
- İstemci adresi başına limit, bir NAT arkasındaki her kullanıcı için tek bir adres, yerelde de her tarayıcı için
  Docker'ın köprü adresini görür; bu yüzden yüksek ayarlıdır: tek bir yoğun kullanıcıyı değil, selleri durdurur
  (ADR-0015). Compose'da servislere yalnız gateway ulaşır; `compose.debug.yml` ile ya da host'ta çalıştırılan bir
  servisle onlar limitsiz olarak doğrudan çağrılabilir, kendi token denetimleri yine geçerlidir.
- Bekleyen bir ters kayıt talebinin süresi dolmaz (ADR-0016); biri bir gün beklediğinde bir alarm çalar (ADR-0018).
- Bildirimler simüle edilir: P1'de müşteri iletişim verisi yoktur, bu yüzden adresler hesap id'sinden türetilir ve
  hiçbir şey teslim edilmez. Bir gönderim, önceki biri başarılı olduktan sonra başarısız olursa bir mesaj iki kez
  gidebilir (en az bir kez); bildirim id'si aynı kalır, yani gerçek bir sağlayıcı kopyayı atabilir.
- audit-service'in dead-letter topic'indeki bir olay, elle yeniden işlenene kadar denetim izinde eksiktir (yöntem
  ADR-0010'da); `CorebankEventDeadLettered` bunu bildirir (ADR-0018). Hash zinciri veritabanı dışında bir yere
  sabitlenmez, bu yüzden her denetim kaydını ve zincir başını yeniden yazan süper kullanıcı yetkili biri fark edilmez
  (ADR-0011).
- İnceleme için işaretlenen havaleler ve ters kayıtlar (`POSTING_ID_CONFLICT`, `RECOVERY_EXHAUSTED`,
  `POSTING_ALREADY_REVERSED`) bir log satırına, bir tablo satırına ve bir kuyruk büyüdüğünde bir alarma sahiptir
  (ADR-0018), ama API'leri yoktur.
- Bir kullanıcı yöneticisi Keycloak'ta müşteri parolalarını sıfırlayabilir ve bir girişin `customer_id`'sini
  ayarlayabilir; ikisi de denetim izinden ayrı olan Keycloak admin olayları olarak kaydedilir (ADR-0012).
- Bir müşteri hesabındaki muhasebe kayıtları satır kilidiyle sıraya girer (ADR-0003 ölçümünde hesap başına saniyede 500'ün biraz
  altında). Bir fon hesabının bakiyesi defter satırları üzerinde bir toplamdır; bu okuma yavaşlarsa planlanan yanıt
  dönemsel anlık görüntülerdir.
- Redis'in kalıcılığı yoktur ve tek örnektir; parolaları konteynerlere ortam değişkeni olarak ulaşır (ADR-0006).
- Kafka olayları hesap sahibi ve alıcı adlarını ve IBAN'ları hâlâ şifresiz taşır (7 gün, dead-letter topic'leri
  14 gün); account-service'in ve transfer-service'in veritabanları, Redis ve yeni denetim kayıtları artık taşımaz
  (ADR-0014). Kafka onları aktarımda şifreler ve yalnız kendi SCRAM kullanıcılarını, her birini ACL'lerle kendi
  topic'leriyle sınırlayarak içeri alır (ADR-0025), ama olayları olduğu gibi saklar. ADR-0014'ten önce yazılmış denetim
  kayıtları düz metin mesajlarını korur, çünkü iz yalnız eklenebilirdir. Yerelde anahtarlar `.env`'dedir; üretimde bir
  KMS ya da HSM ile açılırdı.
- Kafka, istemci ve broker sertifikaları arasında TLS olmayan (mTLS yok) tek bir broker'dır: bir istemci kendini,
  konteynerlere ortam değişkeni olarak ulaşan SCRAM parolasıyla kanıtlar ve olayların tek kopyası bir
  volume'dedir (ADR-0025).
- Kafka 4.3.1, broker tespit çalışırken durursa bir işlemi (transaction) kalıcı olarak açık bırakabilir (KAFKA-20734;
  henüz yayımlanmamış 4.3.3'te düzeltildi). Yukarıdaki komutlar önce tespiti durdurur; Kafka'nın tek başına yeniden
  başlaması, örneğin bir çökmeden sonra, buna yine yol açabilir. O zaman `CorebankConsumerNotConsuming` çalar ve
  `docs/inside-the-setup.md` işlemin nasıl sonlandırılacağını anlatır (ADR-0028).
- Geliştirme gRPC sertifikalarının süresi dolar (sunucu 90 gün, CA 365 gün) ve yalnız başlangıçta okunur: yenilemek
  `docker compose up -d`'yi yeniden ve servislerin yeniden başlatılmasını gerektirir; süre dolmadan önce hiçbir şey
  uyarmaz (ADR-0013). Üretim, token denetiminin altına mTLS eklenmiş cert-manager ya da bir service mesh kullanırdı.
- Kafka bir tüketicinin kimlik bilgilerini ya da erişimini reddederse, tüketici Kafka onu yeniden kabul edene kadar
  hiçbir şey tüketmez. Bu, çalışan servislerin altında yeniden oluşturulan bir Kafka'da, kafka-init kullanıcılarını
  yeniden oluşturana kadar olur. Tüketici 10 saniyede bir yeniden dener ve commit edilmiş offset'inden devam eder
  (ADR-0010). Sağlık durumu UP kalır; 5 dakika boyunca hiçbir şey tüketmezse `CorebankConsumerNotConsuming` çalar
  (ADR-0018).
- Yalnız PostgreSQL; Oracle raporlama profili P1 dışında bırakıldı (Oracle imajı Apple Silicon'da ek özen ister).
- Yaptırım taraması (P4) yalnız sentetik listeler kullanır; her biri yayıncısının XML biçimindedir (OFAC SDN, BM
  konsolide, AB FSF): biçim gerçek, isimler uydurmadır. Gerçek listeler gerçek kişilerin adlarını taşıdığı için hiçbir
  gerçek liste depoya, CI'a ya da demoya girmez (ADR-0031). aml-monitor her listeyi başlarken yapılandırılmış
  dosyasından yükler.
- Bir transferin alıcı adı bir kez, transfer işlendiğinde taranır. Sonradan bir liste değişirse hesap sahipleri yeniden
  taranır, geçmiş transferlerin alıcı adları taranmaz (ADR-0031).
- `auditor1`, AML personeli, kontrol gözden geçirenleri ve bilgi güvenliği görevlileri dışındaki bütün demo kullanıcılarının paylaştığı demo parolasıyla girer. Bu yalnız demo
  içindir: bu rol yaptırım beyaz listesi kayıtlarının notlarını açabildiğinden, gerçek bir kurulumda denetçilerin
  kendi hesapları ve ikinci bir doğrulama adımı olur.

### Sonraki adımlar

P4 kapandıktan sonraya bırakılanlar:

- **Kontrollerin kendi kayıtları henüz silinmiyor.** Koşular, bulgular ve erişim gözden geçirmeleri sekiz yıl sonra
  silinecek (ADR-0033); ilklerinin vadesi Aralık 2034.
- **Denetim döneminin kanıt paketinin panelde sayfası yok.** Paket API üzerinden üretilip indirilir (Demo).
- **İşlem izleme ve kontroller kind üzerinde çalıştırılmadı.** Manifestleri var ve CI onları denetliyor, ama iki servisle
  birlikte bütün sistemin kind üzerinde bir koşusu kayıtlı değil.
- **Yük altında bir alarmın ne kadar hızlı üretildiği ölçülmedi.** Yük testi yalnız havaleleri ve denetim izini kapsıyor.
- **Serbest bırakılmamış bir bellek alanı uyarısı** (Netty, `LEAK`) gateway'in entegrasyon testlerinde ara sıra çıkıyor.
  Nedeninin gateway mi yoksa yalnız testler mi olduğu bilinmiyor.
- **Kafka 4.3.3**, yayımlandığında, açık kalan işlemler için (KAFKA-20734, yukarıda).
