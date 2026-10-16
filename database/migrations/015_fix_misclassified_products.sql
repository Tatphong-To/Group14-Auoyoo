-- รันด้วยมือผ่าน psql กับ DB ที่มีอยู่แล้ว (โปรเจกต์นี้ไม่ได้ใช้ Flyway) — รันซ้ำได้ ไม่พัง
-- เช่น: docker exec -i itproject_db psql -U postgres -d it_project_db -f - < database/migrations/015_fix_misclassified_products.sql
--
-- ย้ายสินค้าที่ scraper จัดหมวดผิด 157 ชิ้น — ชื่อขึ้นต้นด้วยประเภทชัดเจนแต่คำอื่นในชื่อ/สเปกชนะ
-- (classify.py แก้แล้ว: ประเภทที่ขึ้นต้นชื่อชนะคำอื่น — สแครปรอบหน้าไม่จัดผิดแบบนี้อีก)
--   ลำโพง -> หูฟัง 127 (HEADSET ที่สเปกมีคำว่า speaker), ลำโพง -> จอ 16 (จอที่มีลำโพงในตัว),
--   คีย์บอร์ด -> โน้ตบุ๊ก 8 (Surface 2-in-1 "แยกคีย์บอร์ด"), คีย์บอร์ด -> จอ 3, เมาส์ -> จอ 1, หูฟัง -> จอ 1,
--   หูฟัง -> อุปกรณ์เสริม 1 (NOTEBOOK ADAPTER)
-- ไม่รวม: สาย barcode 2 ชิ้น (#633, #634) และสินค้าชุด 46 ชิ้น (คีย์บอร์ด+เมาส์, เมาส์+แผ่นรอง)
--
-- แต่ละแถวระบุ id (ใน DB ที่สร้างรายการนี้) + url ของสินค้า: id ใน DB ของแต่ละเครื่องอาจไม่ตรงกัน (SERIAL ตามลำดับ import)
-- จึงจับคู่ด้วย url (UNIQUE) และหมวดเดิม — รันซ้ำ/สินค้าย้ายไปแล้ว/ไม่มีสินค้านั้น = ไม่เปลี่ยนอะไร

BEGIN;

UPDATE products AS p
SET category = v.to_category, updated_at = NOW()
FROM (VALUES
    -- Speaker -> Headphone (127 ชิ้น)
    (649, 'https://www.advice.co.th/product/headset/oker/headset-oker-oe-2699-black', 'Speaker', 'Headphone'),  -- Headset OKER (OE-2699) Black
    (651, 'https://www.advice.co.th/product/headset/ega/headset-ega-lite-h107-black', 'Speaker', 'Headphone'),  -- Headset EGA LITE (H107) Black
    (652, 'https://www.advice.co.th/product/headset/ega/headset-ega-lite-h109-black', 'Speaker', 'Headphone'),  -- Headset EGA LITE (H109) Black
    (653, 'https://www.advice.co.th/product/headset/ega/headset-ega-lite-h112-black', 'Speaker', 'Headphone'),  -- Headset EGA LITE (H112) Black
    (654, 'https://www.advice.co.th/product/headset/ega/headset-ega-lite-h106-black', 'Speaker', 'Headphone'),  -- Headset EGA LITE (H106) Black
    (655, 'https://www.advice.co.th/product/headset/ega/headset-ega-lite-h106-white', 'Speaker', 'Headphone'),  -- Headset EGA LITE (H106) White
    (656, 'https://www.advice.co.th/product/headset/ega/headset-ega-lite-h111-black', 'Speaker', 'Headphone'),  -- Headset EGA LITE (H111) Black
    (657, 'https://www.advice.co.th/product/headset/ega/headset-ega-lite-h110-black', 'Speaker', 'Headphone'),  -- Headset EGA LITE (H110) Black
    (658, 'https://www.advice.co.th/product/headset/ega/headset-ega-lite-h105-black', 'Speaker', 'Headphone'),  -- Headset EGA LITE (H105) Black
    (659, 'https://www.advice.co.th/product/headset/rapoo/headset-rapoo-h100-aux-black', 'Speaker', 'Headphone'),  -- Headset RAPOO (H100) AUX Black
    (660, 'https://www.advice.co.th/product/headset/rapoo/headset-rapoo-h120-usb-black', 'Speaker', 'Headphone'),  -- Headset RAPOO (H120) USB Black
    (661, 'https://www.advice.co.th/product/headset/rapoo/headset-rapoo-h150s-usb-black', 'Speaker', 'Headphone'),  -- Headset RAPOO (H150S) USB Black
    (663, 'https://www.advice.co.th/product/headset/hp/headset-hp-dhh1601-black', 'Speaker', 'Headphone'),  -- Headset HP (DHH1601) Black
    (664, 'https://www.advice.co.th/product/headset/hp/headset-hp-dhe8001-black', 'Speaker', 'Headphone'),  -- Headset HP (DHE8001) Black
    (665, 'https://www.advice.co.th/product/headset/logitech/headset-logitech-stereo-h111-black', 'Speaker', 'Headphone'),  -- Headset LOGITECH STEREO (H111) Black
    (666, 'https://www.advice.co.th/product/headset/logitech/headset-logitech-stereo-h110-black', 'Speaker', 'Headphone'),  -- Headset LOGITECH STEREO (H110) Black
    (667, 'https://www.advice.co.th/product/headset/logitech/headset-logitech-stereo-h151-black', 'Speaker', 'Headphone'),  -- Headset LOGITECH STEREO (H151) Black
    (668, 'https://www.advice.co.th/product/headset/logitech/headset-logitech-h340-black', 'Speaker', 'Headphone'),  -- Headset LOGITECH (H340) Black
    (669, 'https://www.advice.co.th/product/headset/logitech/headset-logitech-h390-black', 'Speaker', 'Headphone'),  -- Headset LOGITECH (H390) Black
    (670, 'https://www.advice.co.th/product/headset/logitech/headset-logitech-h540-black', 'Speaker', 'Headphone'),  -- Headset LOGITECH (H540) Black
    (671, 'https://www.advice.co.th/product/headset/logitech/headset-logitech-zone300-white', 'Speaker', 'Headphone'),  -- Headset LOGITECH (ZONE300) White
    (672, 'https://www.advice.co.th/product/headset/logitech/headset-logitech-zone300-rose', 'Speaker', 'Headphone'),  -- Headset LOGITECH (ZONE300) Rose
    (673, 'https://www.advice.co.th/product/headset/logitech/headset-logitech-zone300-black', 'Speaker', 'Headphone'),  -- Headset LOGITECH (ZONE300) Black
    (674, 'https://www.advice.co.th/product/headset/other-headset/headset-nubwo-n1-pro-black', 'Speaker', 'Headphone'),  -- Headset NUBWO (N1 PRO) Black
    (675, 'https://www.advice.co.th/product/wireless-headset/beteno/wireless-headset-beteno-bh-300-black', 'Speaker', 'Headphone'),  -- Wireless Headset BETENO (BH-300) Black
    (678, 'https://www.advice.co.th/product/wireless-headset/creative/wireless-headset-creative-zen-hybrid-2-cream', 'Speaker', 'Headphone'),  -- Wireless Headset CREATIVE ZEN HYBRID 2 - Cream
    (679, 'https://www.advice.co.th/product/wireless-headset/creative/wireless-headset-creative-zen-hybrid-2-black', 'Speaker', 'Headphone'),  -- Wireless Headset CREATIVE ZEN HYBRID 2 - Black
    (693, 'https://www.advice.co.th/product/wireless-headset/other-wireless-headset/wireless-headset-jlab-jbuds-lux-anc-mauve', 'Speaker', 'Headphone'),  -- Wireless Headset JLAB (JBUDS LUX ANC) Mauve
    (694, 'https://www.advice.co.th/product/wireless-headset/other-wireless-headset/wireless-headset-marshall-major-iv-brown', 'Speaker', 'Headphone'),  -- Wireless Headset MARSHALL (MAJOR IV) Brown
    (695, 'https://www.advice.co.th/product/wireless-headset/other-wireless-headset/wireless-headset-marshall-major-v-brown', 'Speaker', 'Headphone'),  -- Wireless Headset MARSHALL (MAJOR V) Brown
    (696, 'https://www.advice.co.th/product/wireless-headset/other-wireless-headset/wireless-headset-marshall-major-v-cream', 'Speaker', 'Headphone'),  -- Wireless Headset MARSHALL (MAJOR V ) Cream
    (697, 'https://www.advice.co.th/product/wireless-headset/other-wireless-headset/wireless-headset-marshall-major-v-black', 'Speaker', 'Headphone'),  -- Wireless Headset MARSHALL (MAJOR V) Black
    (698, 'https://www.advice.co.th/product/wireless-headset/other-wireless-headset/wireless-headset-marshall-milton-a-n-c-black', 'Speaker', 'Headphone'),  -- Wireless Headset MARSHALL (Milton A.N.C.) Black
    (713, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-oker-g225-gaming-black-2-1-', 'Speaker', 'Headphone'),  -- HEADSET OKER G225 GAMING BLACK (2.1)
    (714, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-oker-g225-gaming-white-2-1-', 'Speaker', 'Headphone'),  -- HEADSET OKER G225 GAMING WHITE (2.1)
    (715, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-oker-x99-black-2-1-', 'Speaker', 'Headphone'),  -- HEADSET OKER X99 BLACK (2.1)
    (716, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-aula-s605-black-2-1-', 'Speaker', 'Headphone'),  -- HEADSET AULA S605 BLACK (2.1)
    (717, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-nubwo-x98-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET NUBWO X98 BLACK (7.1)
    (718, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-signo-hp833-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET SIGNO HP833 BLACK (7.1)
    (719, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-signo-hp833-white-7-1-', 'Speaker', 'Headphone'),  -- HEADSET SIGNO HP833 WHITE (7.1)
    (720, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-ega-type-h12-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET EGA TYPE H12 BLACK (7.1)
    (721, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-ega-type-h12-white-7-1-', 'Speaker', 'Headphone'),  -- HEADSET EGA TYPE H12 WHITE (7.1)
    (722, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-onikuma-x88-gaming-black-3-5mm-', 'Speaker', 'Headphone'),  -- HEADSET ONIKUMA X88 GAMING BLACK (3.5MM)
    (725, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-ega-gh1-pro-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET EGA GH1 PRO BLACK (7.1)
    (726, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-fantech-hg20-rgb-chief-ii-7-1-', 'Speaker', 'Headphone'),  -- HEADSET FANTECH HG20 RGB CHIEF II (7.1)
    (727, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-fantech-mh88-trinity-black-2-1-', 'Speaker', 'Headphone'),  -- HEADSET FANTECH MH88 TRINITY BLACK (2.1)
    (728, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-signo-hp838-specton-rgb-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET SIGNO HP838 SPECTON RGB BLACK (7.1)
    (729, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-nubwo-x99-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET NUBWO X99 BLACK (7.1)
    (730, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-fantech-hg11-captain-rgb-7-1-', 'Speaker', 'Headphone'),  -- HEADSET FANTECH HG11 CAPTAIN RGB (7.1)
    (731, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-nubwo-x902-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET NUBWO X902 BLACK (7.1)
    (732, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-nubwo-x902-white-7-1-', 'Speaker', 'Headphone'),  -- HEADSET NUBWO X902 WHITE (7.1)
    (733, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-fantech-hg30-carbon-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET FANTECH HG30 CARBON BLACK (7.1)
    (734, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-fantech-hg30-carbon-white-7-1-', 'Speaker', 'Headphone'),  -- HEADSET FANTECH HG30 CARBON WHITE (7.1)
    (736, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-signo-hp836-wardorf-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET SIGNO HP836 WARDORF BLACK (7.1)
    (737, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-signo-hp836-wardorf-white-7-1-', 'Speaker', 'Headphone'),  -- HEADSET SIGNO HP836 WARDORF WHITE (7.1)
    (739, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-corsair-hs35-surround-v2-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET CORSAIR HS35 SURROUND V2 BLACK (7.1)
    (740, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-signo-hp839-zerossa-black-rgb-7-1-', 'Speaker', 'Headphone'),  -- HEADSET SIGNO HP839 ZEROSSA BLACK RGB (7.1)
    (741, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-logitech-g335-black-2-1-', 'Speaker', 'Headphone'),  -- HEADSET LOGITECH G335 BLACK (2.1)
    (742, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-logitech-g335-white-2-1-', 'Speaker', 'Headphone'),  -- HEADSET LOGITECH G335 WHITE (2.1)
    (743, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-corsair-hs35-v3-7-1-', 'Speaker', 'Headphone'),  -- HEADSET CORSAIR HS35 V3 (7.1)
    (744, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-corsair-hs35-v3-white-7-1-', 'Speaker', 'Headphone'),  -- HEADSET CORSAIR HS35 V3 WHITE (7.1)
    (745, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-hyperx-cloud-mini-multi-2-1-', 'Speaker', 'Headphone'),  -- HEADSET HYPERX CLOUD MINI MULTI (2.1)
    (746, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-asus-tuf-a302-h1-gen-ii-7-1-', 'Speaker', 'Headphone'),  -- HEADSET ASUS TUF A302 H1 GEN II (7.1)
    (747, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-razer-blackshark-v2-x-black-7-1-', 'Speaker', 'Headphone'),  -- HEADSET RAZER BLACKSHARK V2 X BLACK (7.1)
    (748, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-hyperx-cloud-stinger-2-2-1-', 'Speaker', 'Headphone'),  -- HEADSET HYPERX CLOUD STINGER 2 (2.1)
    (749, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-asus-tuf-a303-tg-h1-gen-ii-hatsune-miku-edition-7-1-', 'Speaker', 'Headphone'),  -- HEADSET ASUS TUF A303 TG H1 GEN II HATSUNE MIKU EDITION (7.1)
    (750, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-hyperx-cloud-iii-black-2-1-', 'Speaker', 'Headphone'),  -- HEADSET HYPERX CLOUD III BLACK (2.1)
    (751, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-hyperx-cloud-iii-white-2-1-', 'Speaker', 'Headphone'),  -- HEADSET HYPERX CLOUD III WHITE (2.1)
    (752, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-hyperx-cloud-iii-black-red-2-1-', 'Speaker', 'Headphone'),  -- HEADSET HYPERX CLOUD III BLACK RED (2.1)
    (753, 'https://www.advice.co.th/product/gaming-headset/gaming-headset/headset-hyperx-cloud-iii-white-pink-2-1-', 'Speaker', 'Headphone'),  -- HEADSET HYPERX CLOUD III WHITE PINK (2.1)
    (756, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-ega-type-h17-black-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS EGA TYPE H17 BLACK (BLUETOOTH)
    (757, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-ega-type-h17-white-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS EGA TYPE H17 WHITE (BLUETOOTH)
    (758, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-aula-s6-black-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS AULA S6 BLACK (BLUETOOTH/2.1)
    (759, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-aula-s6-blue-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS AULA S6 BLUE (BLUETOOTH/2.1)
    (760, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-aula-g7-black-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS AULA G7 BLACK (BLUETOOTH/2.1)
    (761, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-nubwo-x901-black-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS NUBWO X901 BLACK (BLUETOOTH/7.1)
    (762, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-signo-wp602-astron-white-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS SIGNO WP602 ASTRON WHITE (BLUETOOTH/2.1)
    (763, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-onikuma-gt826-black-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS ONIKUMA GT826 BLACK (BLUETOOTH/2.1)
    (764, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-nubwo-x903-black-purple-bluetooth-2-0-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS NUBWO X903 BLACK PURPLE (BLUETOOTH/2.0)
    (765, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-nubwo-x903-white-black-bluetooth-2-0-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS NUBWO X903 WHITE BLACK (BLUETOOTH/2.0)
    (766, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-ega-h16-black-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS EGA H16 BLACK (BLUETOOTH/2.1)
    (767, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-ega-type-h18-black-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS EGA TYPE H18 BLACK (BLUETOOTH)
    (768, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-fantech-whg04-tamago-ii-black-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS FANTECH WHG04 TAMAGO II BLACK (BLUETOOTH)
    (769, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-fantech-whg04-tamago-ii-white-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS FANTECH WHG04 TAMAGO II WHITE (BLUETOOTH)
    (770, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-nubwo-x900-black-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS NUBWO X900 BLACK (BLUETOOTH/7.1)
    (771, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-onikuma-kumong-b100-white-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS ONIKUMA KUMONG B100 WHITE (BLUETOOTH)
    (772, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-onikuma-gt811-black-bluetooth-2-0-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS ONIKUMA GT811 BLACK (BLUETOOTH/2.0)
    (773, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-onikuma-mew-b5-rgb-cat-ear-ivory-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS ONIKUMA MEW B5 RGB CAT EAR IVORY (BLUETOOTH/2.1)
    (774, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-onikuma-kuma-b2-white-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS ONIKUMA KUMA B2 WHITE (BLUETOOTH/7.1)
    (775, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-onikuma-gt802-black-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS ONIKUMA GT802 BLACK (BLUETOOTH/2.1)
    (776, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-nubwo-x99pro-black-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS NUBWO X99PRO BLACK (BLUETOOTH/7.1)
    (777, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-signo-wp601-marlos-black-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS SIGNO WP601 MARLOS BLACK (BLUETOOTH/7.1)
    (778, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-hyperx-cloud-jet-black-bluetooth-2-0-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS HYPERX CLOUD JET BLACK (BLUETOOTH/2.0)
    (779, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-hyperx-cloud-jet-blue-bluetooth-2-0-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS HYPERX CLOUD JET BLUE (BLUETOOTH/2.0)
    (780, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-logitech-g321-black-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS LOGITECH G321 BLACK (BLUETOOTH)
    (782, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-logitech-g325-black-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS LOGITECH G325 BLACK (BLUETOOTH)
    (783, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-logitech-g325-white-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS LOGITECH G325 WHITE (BLUETOOTH)
    (786, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-razer-barracuda-x-black-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS RAZER BARRACUDA X BLACK (BLUETOOTH/7.1)
    (787, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-razer-barracuda-x-mercury-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS RAZER BARRACUDA X MERCURY (BLUETOOTH/7.1)
    (788, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-hyperx-cloud-stinger-2-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS HYPERX CLOUD STINGER 2 (7.1)
    (789, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-corsair-hs80-max-rgb-steel-gray-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS CORSAIR HS80 MAX RGB STEEL GRAY (BLUETOOTH/7.1)
    (790, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-hyperx-cloud-flight-2-black-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS HYPERX CLOUD FLIGHT 2 BLACK (BLUETOOTH/7.1)
    (791, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-hyperx-cloud-flight-2-white-bluetooth-7-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS HYPERX CLOUD FLIGHT 2 WHITE (BLUETOOTH/7.1)
    (792, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-logitech-g522-lightspeed-black-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS LOGITECH G522 LIGHTSPEED BLACK (BLUETOOTH/2.1)
    (793, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-logitech-g522-lightspeed-white-bluetooth-2-1-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS LOGITECH G522 LIGHTSPEED WHITE (BLUETOOTH/2.1)
    (794, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-hyperx-cloud-iii-s-white', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS HYPERX CLOUD III S WHITE
    (795, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-hyperx-cloud-mix-2-black-bluetooth-', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS HYPERX CLOUD MIX 2 BLACK (BLUETOOTH)
    (796, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-a703-rog-delta-ii-kjp-wht', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS A703 ROG DELTA II-KJP/WHT
    (797, 'https://www.advice.co.th/product/gaming-headset-wireless/gaming-headset-wireless/headset-wireless-hyperx-cloud-alpha-2', 'Speaker', 'Headphone'),  -- HEADSET WIRELESS HYPERX CLOUD ALPHA 2
    (7715, 'https://www.jib.co.th/web/product/readProduct/81147/1420/HEADSET--หูฟัง--ONIKUMA-X22---WHITE', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) ONIKUMA X22 - WHITE
    (7716, 'https://www.jib.co.th/web/product/readProduct/80255/1420/HEADSET--หูฟัง--ONIKUMA-X88---BLACK', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) ONIKUMA X88 - BLACK
    (7746, 'https://www.jib.co.th/web/product/readProduct/81145/1420/HEADSET--หูฟัง--ONIKUMA-X22---BLACK', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) ONIKUMA X22 - BLACK
    (7752, 'https://www.jib.co.th/web/product/readProduct/78069/1420/WIRELESS-HEADSET--หูฟังไร้สาย--ONIKUMA-GT803---BLACK', 'Speaker', 'Headphone'),  -- WIRELESS HEADSET (หูฟังไร้สาย) ONIKUMA GT803 - BLACK
    (7753, 'https://www.jib.co.th/web/product/readProduct/78029/1420/WIRELESS-HEADSET--หูฟังไร้สาย--LOGITECH-ZONE-300---OFF-WHITE', 'Speaker', 'Headphone'),  -- WIRELESS HEADSET (หูฟังไร้สาย) LOGITECH ZONE 300 - OFF-WHITE
    (7759, 'https://www.jib.co.th/web/product/readProduct/81205/1420/HEADSET--หูฟัง--EGA-LITE-H112---BLACK', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) EGA LITE H112 - BLACK
    (7766, 'https://www.jib.co.th/web/product/readProduct/78205/1420/WIRELESS-HEADSET--หูฟังไร้สาย--ONIKUMA-GT803---WHITE', 'Speaker', 'Headphone'),  -- WIRELESS HEADSET (หูฟังไร้สาย) ONIKUMA GT803 - WHITE
    (7783, 'https://www.jib.co.th/web/product/readProduct/78028/1420/WIRELESS-HEADSET--หูฟังไร้สาย--LOGITECH-ZONE-300---ROSE', 'Speaker', 'Headphone'),  -- WIRELESS HEADSET (หูฟังไร้สาย) LOGITECH ZONE 300 - ROSE
    (7785, 'https://www.jib.co.th/web/product/readProduct/73498/1420/HEADSET--หูฟัง--RAPOO-H150S--BLACK-', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) RAPOO H150S (BLACK)
    (7808, 'https://www.jib.co.th/web/product/readProduct/76845/1420/HEADSET--หูฟัง--ONIKUMA-X29---BLACK', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) ONIKUMA X29 - BLACK
    (7812, 'https://www.jib.co.th/web/product/readProduct/75100/1420/HEADSET--หูฟัง--AULA-S608---BLACK', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) AULA S608 - BLACK
    (7833, 'https://www.jib.co.th/web/product/readProduct/76855/1420/HEADSET--หูฟัง--ONIKUMA-X80---BLACK', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) ONIKUMA X80 - BLACK
    (7860, 'https://www.jib.co.th/web/product/readProduct/76849/1420/HEADSET--หูฟัง--ONIKUMA-X30---BLACK', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) ONIKUMA X30 - BLACK
    (7870, 'https://www.jib.co.th/web/product/readProduct/73803/1420/WIRELESS-HEADSET--หูฟังไร้สาย--ONIKUMA-KUKU-RABBIT--WHITE-BLUE-', 'Speaker', 'Headphone'),  -- WIRELESS HEADSET (หูฟังไร้สาย) ONIKUMA KUKU RABBIT (WHITE-BLUE)
    (7972, 'https://www.jib.co.th/web/product/readProduct/58349/1420/HEADSET--หูฟัง--MICROPACK-MHP-02--BLACK-', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) MICROPACK MHP-02 (BLACK)
    (7973, 'https://www.jib.co.th/web/product/readProduct/58337/1420/HEADSET--หูฟัง--MICROPACK-MHP-01--BLACK-', 'Speaker', 'Headphone'),  -- HEADSET (หูฟัง) MICROPACK MHP-01 (BLACK)
    (8119, 'https://www.jib.co.th/web/product/readProduct/81922/1420/TRUE-WIRELESS-HEADPHONE--หูฟังทรูไวร์เลส--UGREEN-WS213---FITBUDS-WHITE-65387', 'Speaker', 'Headphone'),  -- TRUE WIRELESS HEADPHONE (หูฟังทรูไวร์เลส) UGREEN WS213 - FITBUDS WHITE
    (8150, 'https://www.jib.co.th/web/product/readProduct/81917/1420/TRUE-WIRELESS-HEADPHONE--หูฟังทรูไวร์เลส--UGREEN-WS213---FITBUDS-BLACK-65655', 'Speaker', 'Headphone'),  -- TRUE WIRELESS HEADPHONE (หูฟังทรูไวร์เลส) UGREEN WS213 - FITBUDS BLACK
    -- Speaker -> Monitor (16 ชิ้น)
    (5059, 'https://www.jib.co.th/web/product/readProduct/81784/58/Monitor--จอมอนิเตอร์--Lenovo-L24-4C-67DDKAC6TH---23-8-Inch-IPS-FHD-144Hz-AMD-Freesync', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Lenovo L24-4C 67DDKAC6TH - 23.8 Inch IPS FHD 144
    (5076, 'https://www.jib.co.th/web/product/readProduct/82302/58/Monitor--จอมอนิเตอร์--MSI-Pro-MP273W-E14A---27-Inch-IPS-FHD-144Hz-AMD-FreeSync', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) MSI Pro MP273W E14A - 27 Inch IPS FHD 144Hz AMD 
    (5091, 'https://www.jib.co.th/web/product/readProduct/81700/58/Monitor--จอมอนิเตอร์--Dell-S2725DSM---27-Inch-IPS-2K-144Hz-AMD-FreeSync', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Dell S2725DSM - 27 Inch IPS 2K 144Hz AMD FreeSyn
    (5112, 'https://www.jib.co.th/web/product/readProduct/81789/58/Monitor--จอมอนิเตอร์--Lenovo-L27-4C-67DEKAC1TH---27-Inch-IPS-FHD-144Hz-AMD-FreeSync', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Lenovo L27-4C 67DEKAC1TH - 27 Inch IPS FHD 144Hz
    (5149, 'https://www.jib.co.th/web/product/readProduct/81611/58/Monitor--จอมอนิเตอร์--LG-Smart-Monitor-34U601SA-W---34-Inch-VA-2K-100Hz', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) LG Smart Monitor 34U601SA-W - 34 Inch VA 2K 100H
    (5159, 'https://www.jib.co.th/web/product/readProduct/77498/58/Monitor--จอมอนิเตอร์--Dell-Pro-E2225HSM---21-5-Inch-VA-FHD-100Hz-SNSE2225HSM', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Dell Pro E2225HSM - 21.5 Inch VA FHD 100Hz SNSE2
    (5177, 'https://www.jib.co.th/web/product/readProduct/79297/58/Monitor--จอมอนิเตอร์--Dell-S2725QS---27-Inch-IPS-4K-120Hz-AMD-FreeSync-Premium', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Dell S2725QS - 27 Inch IPS 4K 120Hz AMD FreeSync
    (5183, 'https://www.jib.co.th/web/product/readProduct/78060/58/Monitor--จอมอนิเตอร์--Dell-S2725QC---27-Inch-IPS-4K-120Hz-AMD-FreeSync-Premium-USB-C', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Dell S2725QC - 27 Inch IPS 4K 120Hz AMD FreeSync
    (5209, 'https://www.jib.co.th/web/product/readProduct/79089/58/Monitor--จอมอนิเตอร์--Dell-S3225QS---31-5-Inch-VA-4K-120Hz-AMD-FreeSync-Premium', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Dell S3225QS - 31.5 Inch VA 4K 120Hz AMD FreeSyn
    (5251, 'https://www.jib.co.th/web/product/readProduct/76622/58/Monitor--จอมอนิเตอร์--Asus-TUF-Gaming-VG259Q5A---24-5-Inch-IPS-FHD-200Hz-AMD-FreeSync-Premium', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Asus TUF Gaming VG259Q5A - 24.5 Inch IPS FHD 200
    (5299, 'https://www.jib.co.th/web/product/readProduct/75892/58/MONITOR-จอมอนิเตอร์--LENOVO-THINKVISION-P49W-30---49-INCH-ULTRA-WIDE-IPS-DQHD-60Hz--63D1RAR1WW-', 'Speaker', 'Monitor'),  -- MONITOR(จอมอนิเตอร์) LENOVO THINKVISION P49W-30 - 49 INCH ULTRA WIDE I
    (5325, 'https://www.jib.co.th/web/product/readProduct/71978/58/MONITOR--จอมอนิเตอร์--HP-SERIES-5---27-INCH-FHD-WITH-SPEAKERS-527SW--94F47AA-AKL-', 'Speaker', 'Monitor'),  -- MONITOR (จอมอนิเตอร์) HP SERIES 5 - 27 INCH FHD WITH SPEAKERS 527SW (9
    (5327, 'https://www.jib.co.th/web/product/readProduct/71975/58/MONITOR--จอมอนิเตอร์--HP-SERIES-5---23-8-INCH-FHD-WITH-SPEAKERS-524SA--94C37AA-AKL-', 'Speaker', 'Monitor'),  -- MONITOR (จอมอนิเตอร์) HP SERIES 5 - 23.8 INCH FHD WITH SPEAKERS 524SA 
    (5354, 'https://www.jib.co.th/web/product/readProduct/58830/58/Monitor--จอมอนิเตอร์--Viewsonic-Va3209-Mh---31-5-Inch-Ips-Fhd-75Hz', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Viewsonic Va3209-Mh - 31.5 Inch Ips Fhd 75Hz
    (5358, 'https://www.jib.co.th/web/product/readProduct/63126/58/Monitor--จอมอนิเตอร์--Dell-P2424HT---23-8-Inch-IPS-FHD-60Hz-Touch-Screen', 'Speaker', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Dell P2424HT - 23.8 Inch IPS FHD 60Hz Touch Scre
    (5423, 'https://www.jib.co.th/web/product/readProduct/46812/58/MONITOR--จอมอนิเตอร์--ASUS-PROART-PA247CV---23-8-INCH-IPS-FHD-75Hz-USB-C', 'Speaker', 'Monitor'),  -- MONITOR (จอมอนิเตอร์) ASUS PROART PA247CV - 23.8 INCH IPS FHD 75Hz USB
    -- Keyboard -> Notebook (8 ชิ้น)
    (3876, 'https://www.jib.co.th/web/product/readProduct/78011/24/NOTEBOOK-2-IN-1--โน้ตบุ๊คแบบแยกคีย์บอร์ด--MICROSOFT-SURFACE-PRO-12-INCH---SNAPDRAGON-X-PLUS-16GB-512GB-PLATINUM', 'Keyboard', 'Notebook'),  -- NOTEBOOK 2 IN 1 (โน้ตบุ๊คแบบแยกคีย์บอร์ด) MICROSOFT SURFACE PRO 12-INC
    (3877, 'https://www.jib.co.th/web/product/readProduct/68779/24/NOTEBOOK-2-IN-1--โน้ตบุ๊คแบบแยกคีย์บอร์ด--MICROSOFT-SURFACE-PRO-11PLS-16-256-SC--THAI---PLATINUM-', 'Keyboard', 'Notebook'),  -- NOTEBOOK 2 IN 1 (โน้ตบุ๊คแบบแยกคีย์บอร์ด) MICROSOFT SURFACE PRO 11PLS/
    (3927, 'https://www.jib.co.th/web/product/readProduct/85899/24/NOTEBOOK-2-IN-1--โน้ตบุ๊คแบบแยกคีย์บอร์ด--MICROSOFT-SURFACE-PRO-13-M12-16GB-1TB-OLED---BLACK', 'Keyboard', 'Notebook'),  -- NOTEBOOK 2 IN 1 (โน้ตบุ๊คแบบแยกคีย์บอร์ด) MICROSOFT SURFACE PRO 13 M12
    (3928, 'https://www.jib.co.th/web/product/readProduct/85896/24/NOTEBOOK-2-IN-1--โน้ตบุ๊คแบบแยกคีย์บอร์ด--MICROSOFT-SURFACE-PRO-13-M10-16GB-256GB-LCD---PLATINUM', 'Keyboard', 'Notebook'),  -- NOTEBOOK 2 IN 1 (โน้ตบุ๊คแบบแยกคีย์บอร์ด) MICROSOFT SURFACE PRO 13 M10
    (3932, 'https://www.jib.co.th/web/product/readProduct/85054/24/NOTEBOOK-2-IN-1--โน้ตบุ๊คแบบแยกคีย์บอร์ด--ASUS-ZENBOOK-DUO-UX8407AA-SN749WA---MOHER-GRAY', 'Keyboard', 'Notebook'),  -- NOTEBOOK 2 IN 1 (โน้ตบุ๊คแบบแยกคีย์บอร์ด) ASUS ZENBOOK DUO UX8407AA-SN
    (3943, 'https://www.jib.co.th/web/product/readProduct/85898/24/NOTEBOOK-2-IN-1--โน้ตบุ๊คแบบแยกคีย์บอร์ด--MICROSOFT-SURFACE-PRO-13-M12-16GB-512GB-OLED---BLACK', 'Keyboard', 'Notebook'),  -- NOTEBOOK 2 IN 1 (โน้ตบุ๊คแบบแยกคีย์บอร์ด) MICROSOFT SURFACE PRO 13 M12
    (3944, 'https://www.jib.co.th/web/product/readProduct/85897/24/NOTEBOOK-2-IN-1--โน้ตบุ๊คแบบแยกคีย์บอร์ด--MICROSOFT-SURFACE-PRO-13-M10-16GB-512GB-LCD---PLATINUM', 'Keyboard', 'Notebook'),  -- NOTEBOOK 2 IN 1 (โน้ตบุ๊คแบบแยกคีย์บอร์ด) MICROSOFT SURFACE PRO 13 M10
    (3947, 'https://www.jib.co.th/web/product/readProduct/78010/24/NOTEBOOK-2-IN-1--โน้ตบุ๊คแบบแยกคีย์บอร์ด--MICROSOFT-SURFACE-PRO-12-INCH---SNAPDRAGON-X-PLUS-16GB-256GB-PLATINUM', 'Keyboard', 'Notebook'),  -- NOTEBOOK 2 IN 1 (โน้ตบุ๊คแบบแยกคีย์บอร์ด) MICROSOFT SURFACE PRO 12-INC
    -- Keyboard -> Monitor (3 ชิ้น)
    (5249, 'https://www.jib.co.th/web/product/readProduct/76927/58/MONITOR--จอมอนิเตอร์--ASUS-VT169HE---15-6-INCH-IPS-FHD-60Hz-TOUCH', 'Keyboard', 'Monitor'),  -- MONITOR (จอมอนิเตอร์) ASUS VT169HE - 15.6 INCH IPS FHD 60Hz TOUCH
    (5274, 'https://www.jib.co.th/web/product/readProduct/75310/58/Monitor--จอมอนิเตอร์--Benq-EX251---24-5-Inch-IPS-FHD-220Hz-AMD-FreeSync-USB-C', 'Keyboard', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Benq EX251 - 24.5 Inch IPS FHD 220Hz AMD FreeSyn
    (5305, 'https://www.jib.co.th/web/product/readProduct/75307/58/Monitor--จอมอนิเตอร์--Benq-EX271U---27-Inch-IPS-4K-165Hz-AMD-FreeSync-Premium-USB-C', 'Keyboard', 'Monitor'),  -- Monitor (จอมอนิเตอร์) Benq EX271U - 27 Inch IPS 4K 165Hz AMD FreeSync 
    -- Headphone -> Monitor (1 ชิ้น)
    (3215, 'https://www.bnn.in.th/th/p/dahua-monitor-dhi-lm30-e330cw-va-200hz-6939554902802_z338nv?ref=category&verify=1', 'Headphone', 'Monitor'),  -- จอมอนิเตอร์ DAHUA DHI-LM30-E330CW (VA 200Hz Curved)
    -- Headphone -> Accessories (1 ชิ้น)
    (4008, 'https://www.jib.co.th/web/product/readProduct/70774/24/NOTEBOOK-ADAPTER--อะแดปเตอร์สำหรับโน้ตบุ๊ค--INNERGIE-C10-LITE-100W-LAPTOP-POWER-ADAPTER--ADP-100SBDBLA-', 'Headphone', 'Accessories'),  -- NOTEBOOK ADAPTER (อะแดปเตอร์สำหรับโน้ตบุ๊ค) INNERGIE C10 LITE 100W LAP
    -- Mouse -> Monitor (1 ชิ้น)
    (5185, 'https://www.jib.co.th/web/product/readProduct/77999/58/Monitor--จอมอนิเตอร์--Asus-TUF-Gaming-VG27AQ5A---27-Inch-IPS-2K-210Hz-AMD-FreeSync-Premium', 'Mouse', 'Monitor')   -- Monitor (จอมอนิเตอร์) Asus TUF Gaming VG27AQ5A - 27 Inch IPS 2K 210Hz 
) AS v(id, url, from_category, to_category)
WHERE p.url = v.url AND p.category = v.from_category;

COMMIT;
