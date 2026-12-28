(() => {
  "use strict";

  // =========================================================================
  // Data Simulasi Preview (seluruh nama dan angka adalah simulasi lokal)
  // =========================================================================
  const TOUR_STEPS = [
    ["Setup 3 langkah yang fokus", "Atur identitas toko dan PIN Master di langkah 1, pertanyaan pemulihan offline di langkah 2, lalu akun kasir opsional di langkah 3."],
    ["Ganti shift PIN & pemulihan inline", "Pilih kartu akun untuk melihat ruang lingkup hak akses. Salah 5 kali mengunci keypad 30 detik; lupa PIN Master dipulihkan langsung tanpa popup."],
    ["Meja kasir: quick-tap & zona jempol", "Strip Sering dibeli menambah item 1 ketuk, sementara kolom cari, scan barcode, dan slip belanja berada di bagian bawah agar dijangkau ibu jari."],
    ["Multi-satuan langsung di baris produk", "Produk eceran dan grosir (seperti Botol dan Dus) menampilkan tombol satuan langsung di katalog tanpa membuka dialog pilihan."],
    ["Scanner barcode jeda 2 detik (FR-05)", "Tombol Scan membuka viewfinder dengan proteksi anti-dobel-scan 2 detik dan total keranjang aktif di layar."],
    ["Checkout 2 tahap & uang pas dinamis", "Tinjau item dan atur diskon inline tanpa prompt sistem, lalu pindah ke tab Bayar dengan tombol nominal uang yang dihitung otomatis dari total nota."],
    ["Buku stok berbasis pengecualian", "Kartu triase Habis, Tipis, dan Expired langsung menyaring daftar. Baris gudang ringkas dan bisa dibuka untuk aksi masuk, retur, edit, atau arsip."],
    ["Daftar kulakan & impor massal CSV", "Tombol Kulakan merangkum barang menipis beserta estimasi modal, salin pesan WA supplier, dan restock massal sekaligus."],
    ["Riwayat & kasbon master-detail", "Di Tablet dan Lebar, detail nota atau kartu cicilan kasbon terbuka berdampingan. Void khusus Master muncul inline dengan alasan min. 5 karakter."],
    ["Meja pemilik: laba/rugi akrual & backup", "Kartu laba bersih akrual (Omzet - Diskon - HPP Snapshot) terpisah tegas dari piutang kasbon, lengkap dengan template struk 58/80mm dan backup JSON DB v3."]
  ];

  const PRINTER_PRESETS = [
    { name: "RPP02N (Thermal 58mm)", mac: "66:32:A1:40:9B:12" },
    { name: "EPPOS EP58M (Thermal 58mm)", mac: "0F:02:18:72:C4:01" },
    { name: "Printer Kasir 80mm BT", mac: "DC:0D:30:88:11:5A" }
  ];

  const OWNER_PANEL_TITLES = {
    profitLoss: "Laporan laba/rugi akrual",
    storePin: "Akun toko & PIN Master",
    cashiers: "Akun kasir",
    auditLogs: "Log aktivitas stok & harga (BR-02)",
    receiptTemplate: "Template struk (58mm / 80mm)",
    bluetooth: "Scanner & printer Bluetooth",
    backupPlan: "Backup lokal JSON & paket",
    diagnostics: "Log error & diagnostik",
    tour: "Panduan aplikasi (tur 10 langkah)"
  };

  function createInitialState() {
    return {
      route: "main", // setup | login | main
      activeTab: "kasir", // kasir | barang | transaksi | profil
      viewport: "phone", // phone | tablet | wide
      scale: "normal", // normal | large
      stateMode: "ready", // ready | empty | loading | error
      currentRole: "MASTER", // MASTER | KASIR

      setupStep: 1,
      setupPlan: "FREE",

      store: {
        name: "Toko Sembako Simulasi",
        address: "Jl. Pasar Baru No. 14 (Simulasi)",
        phone: "0812-0000-0000",
        minStockDefault: 5,
        deviceCode: "D1",
        plan: "FREE",
        paperSize: 58,
        header: "TOKO SEMBAKO SIMULASI",
        footer: "Terima kasih telah berbelanja.",
        showLogo: true,
        recoveryQuestion: "Nama kota kelahiran?",
        recoveryAnswer: "bandung",
        savedPrinterName: "RPP02N (Thermal 58mm)",
        savedPrinterMac: "66:32:A1:40:9B:12"
      },

      users: [
        { id: "u-master", name: "Hendra (Simulasi)", role: "MASTER", pin: "1234", active: true, failed: 0, lockedUntil: 0 },
        { id: "u-kasir", name: "Rina (Simulasi)", role: "KASIR", pin: "1234", active: true, failed: 0, lockedUntil: 0 }
      ],
      selectedLoginUserId: "u-master",
      pinBuffer: "",
      loginRecoveryOpen: false,
      lockTimer: null,

      products: [
        {
          id: "p1", name: "Beras Pandan Wangi 5kg", barcode: "8993001005001", category: "Sembako",
          baseUnit: "Karung", costPrice: 64000, sellPrice: 72000, stockQty: 4, minStock: 5,
          expiredDate: "", archived: false,
          units: [{ id: "u1", name: "Karung", conv: 1, price: 72000 }]
        },
        {
          id: "p2", name: "Minyak Goreng Kemasan 1L", barcode: "8991002101012", category: "Sembako",
          baseUnit: "Botol", costPrice: 15500, sellPrice: 18000, stockQty: 24, minStock: 6,
          expiredDate: "2027-06-30", archived: false,
          units: [
            { id: "u2a", name: "Botol", conv: 1, price: 18000 },
            { id: "u2b", name: "Dus", conv: 12, price: 205000 }
          ]
        },
        {
          id: "p3", name: "Indomie Goreng Original", barcode: "8998866200011", category: "Mie Instan",
          baseUnit: "Pcs", costPrice: 2800, sellPrice: 3500, stockQty: 80, minStock: 15,
          expiredDate: "2027-04-15", archived: false,
          units: [
            { id: "u3a", name: "Pcs", conv: 1, price: 3500 },
            { id: "u3b", name: "Dus", conv: 40, price: 130000 }
          ]
        },
        {
          id: "p4", name: "Teh Botol Kemasan 450ml", barcode: "8996001300450", category: "Minuman",
          baseUnit: "Botol", costPrice: 4200, sellPrice: 5500, stockQty: 18, minStock: 8,
          expiredDate: "2027-01-10", archived: false,
          units: [{ id: "u4", name: "Botol", conv: 1, price: 5500 }]
        },
        {
          id: "p5", name: "Gula Pasir Lokal 1kg", barcode: "8991100220015", category: "Sembako",
          baseUnit: "Bungkus", costPrice: 15000, sellPrice: 17500, stockQty: 0, minStock: 6,
          expiredDate: "", archived: false,
          units: [{ id: "u5", name: "Bungkus", conv: 1, price: 17500 }]
        },
        {
          id: "p6", name: "Sabun Cuci Piring 750ml", barcode: "8999999007501", category: "Kebutuhan",
          baseUnit: "Pouch", costPrice: 11500, sellPrice: 14000, stockQty: 11, minStock: 4,
          expiredDate: "", archived: false,
          units: [{ id: "u6", name: "Pouch", conv: 1, price: 14000 }]
        }
      ],

      kasirQuery: "",
      kasirCategory: "Semua",
      checkoutStage: "review", // review | pay
      editingDiscKey: null,
      cart: [
        { key: "p2::u2a", productId: "p2", unitId: "u2a", unitName: "Botol", conv: 1, unitPrice: 18000, costPrice: 15500, qty: 2, itemDiscount: 0 },
        { key: "p3::u3a", productId: "p3", unitId: "u3a", unitName: "Pcs", conv: 1, unitPrice: 3500, costPrice: 2800, qty: 4, itemDiscount: 0 }
      ],
      orderDiscount: 0,
      payMethod: "TUNAI",
      paidInput: "50000",
      kasbonDraft: { name: "", phone: "", address: "" },
      lastScan: { code: "", at: 0 },

      barangQuery: "",
      barangFilter: "ALL", // ALL | EMPTY | LOW | EXPIRING | ARCHIVED
      expandedProductId: null,

      trxMode: "HISTORY", // HISTORY | KASBON
      trxFilter: "TODAY", // TODAY | WEEK | ALL | VOID | RETUR (or UNPAID | PAID | ALL)
      selectedTrxId: "t3",
      selectedKasbonId: "k1",
      voidConfirmTrxId: null,
      kasbonPayMethod: "TUNAI",
      invoiceSeq: 4,
      transactions: [
        {
          id: "t3", invoiceNo: "NATA-D1-20261228-0003", dateLabel: "28 Des 2026, 09:15", bucket: "TODAY", weekIndex: 3,
          cashierName: "Hendra (Simulasi)", method: "TUNAI", status: "COMPLETED",
          gross: 50000, discount: 0, hpp: 42200, total: 50000, paid: 50000, change: 0,
          items: [
            { productId: "p2", conv: 1, name: "Minyak Goreng Kemasan 1L", unit: "Botol", qty: 2, unitPrice: 18000, subtotal: 36000 },
            { productId: "p3", conv: 1, name: "Indomie Goreng Original", unit: "Pcs", qty: 4, unitPrice: 3500, subtotal: 14000 }
          ],
          voidReason: "", voidBy: ""
        },
        {
          id: "t2", invoiceNo: "NATA-D1-20261228-0002", dateLabel: "28 Des 2026, 08:40", bucket: "TODAY", weekIndex: 3,
          cashierName: "Rina (Simulasi)", method: "KASBON", status: "COMPLETED", customerName: "Ibu Sari (Simulasi)",
          gross: 108000, discount: 0, hpp: 95000, total: 108000, paid: 108000, change: 0,
          items: [
            { productId: "p1", conv: 1, name: "Beras Pandan Wangi 5kg", unit: "Karung", qty: 1, unitPrice: 72000, subtotal: 72000 },
            { productId: "p2", conv: 1, name: "Minyak Goreng Kemasan 1L", unit: "Botol", qty: 2, unitPrice: 18000, subtotal: 36000 }
          ],
          voidReason: "", voidBy: ""
        },
        {
          id: "t1", invoiceNo: "NATA-D1-20261222-0001", dateLabel: "22 Des 2026, 10:05", bucket: "WEEK", weekIndex: 2,
          cashierName: "Hendra (Simulasi)", method: "QRIS", status: "COMPLETED",
          gross: 158000, discount: 3000, hpp: 132000, total: 155000, paid: 155000, change: 0,
          items: [
            { productId: "p3", conv: 40, name: "Indomie Goreng Original", unit: "Dus", qty: 1, unitPrice: 130000, subtotal: 130000 },
            { productId: "p6", conv: 1, name: "Sabun Cuci Piring 750ml", unit: "Pouch", qty: 2, unitPrice: 14000, subtotal: 28000 }
          ],
          voidReason: "", voidBy: ""
        }
      ],

      kasbons: [
        {
          id: "k1", trxId: "t2", invoiceNo: "NATA-D1-20261228-0002", dateLabel: "28 Des 2026, 08:40",
          customerName: "Ibu Sari (Simulasi)", phone: "0813-0000-0001",
          totalDebt: 108000, paidDebt: 40000, status: "BELUM_LUNAS",
          payments: [
            { at: "28 Des 2026, 09:10", amount: 40000, method: "TUNAI", by: "Hendra (Simulasi)", note: "Cicilan pertama" }
          ]
        }
      ],

      auditLogs: [
        { at: "28 Des 2026, 09:15", action: "SALE", role: "MASTER", delta: -6, product: "Minyak & Indomie", note: "Checkout NATA-D1-20261228-0003" },
        { at: "27 Des 2026, 16:00", action: "RESTOCK", role: "MASTER", delta: 24, product: "Minyak Goreng Kemasan 1L", note: "Stok masuk 2 Dus dari supplier" },
        { at: "26 Des 2026, 14:20", action: "RETUR", role: "KASIR", delta: -2, product: "Teh Botol Kemasan 450ml", note: "Barang rusak saat bongkar" }
      ],

      diagLogs: [
        { time: "09:15:04", cat: "ACTION", isError: false, msg: "Checkout simulasi NATA-D1-20261228-0003 selesai" },
        { time: "09:00:00", cat: "UI", isError: false, msg: "Preview UX Buku Kas Tinta & Kertas siap digunakan" }
      ],

      activeOwnerPanel: "profitLoss",
      profilPhoneSubpage: false,
      reportMonthOffset: 0,
      auditFilter: "ALL",
      tourStep: 0,
      resetPinBoxOpen: false,
      resetCashierId: null,
      activeModalKind: null,
      lastFocusedBeforeModal: null
    };
  }

  let state = createInitialState();

  // =========================================================================
  // Utilitas Umum
  // =========================================================================
  const $ = (id) => document.getElementById(id);

  function rp(num) {
    const n = Math.round(Number(num) || 0);
    const sign = n < 0 ? "-" : "";
    return sign + "Rp" + Math.abs(n).toLocaleString("id-ID");
  }

  function initials(name) {
    const words = String(name || "KS")
      .replace(/\([^)]*\)/g, " ")
      .replace(/[^a-zA-Z0-9\s]/g, " ")
      .trim()
      .split(/\s+/)
      .filter(Boolean);
    if (words.length >= 2) return (words[0][0] + words[1][0]).toUpperCase();
    if (words.length === 1) return words[0].slice(0, 2).toUpperCase();
    return "KS";
  }

  function esc(str) {
    return String(str == null ? "" : str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function escSel(str) {
    if (typeof CSS !== "undefined" && typeof CSS.escape === "function") return CSS.escape(str);
    return String(str).replace(/([^\w-])/g, "\\$1");
  }

  function nowTimeLabel() {
    const d = new Date();
    const pad = (x) => String(x).padStart(2, "0");
    return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
  }

  function nowShortDate() {
    const d = new Date();
    const pad = (x) => String(x).padStart(2, "0");
    return `Hari ini, ${pad(d.getHours())}:${pad(d.getMinutes())}`;
  }

  function isSplitViewport() {
    return state.viewport !== "phone" && window.innerWidth > 620;
  }

  function isExpiringSoon(dateStr) {
    if (!dateStr) return false;
    // Reference preview date: 2026-12-28 (within 30 days)
    const refMs = Date.parse("2026-12-28T00:00:00Z");
    const targetMs = Date.parse(dateStr + "T00:00:00Z");
    if (Number.isNaN(targetMs)) return false;
    const days = (targetMs - refMs) / (1000 * 60 * 60 * 24);
    return days <= 30;
  }

  function logDiag(cat, msg, isError = false) {
    state.diagLogs.unshift({ time: nowTimeLabel(), cat, isError, msg });
    if (state.diagLogs.length > 60) state.diagLogs.pop();
  }

  let toastTimer = null;
  function showToast(msg) {
    const el = $("toastRegion");
    if (!el) return;
    el.textContent = msg;
    el.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
      el.hidden = true;
    }, 2600);
  }

  function copyText(text, successMsg) {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(
        () => showToast(successMsg),
        () => showToast(successMsg + " (simulasi)")
      );
    } else {
      showToast(successMsg + " (simulasi)");
    }
  }

  function downloadFile(filename, content, mimeType) {
    const blob = new Blob([content], { type: mimeType });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 500);
  }

  function activeUser() {
    return state.users.find((u) => u.role === state.currentRole && u.active) || state.users[0];
  }

  function getProduct(id) {
    return state.products.find((p) => p.id === id);
  }

  function catMarkerClass(cat) {
    const l = (cat || "").toLowerCase();
    if (l.includes("sembako") || l.includes("beras") || l.includes("minyak") || l.includes("gula")) return "is-sembako";
    if (l.includes("minum") || l.includes("mie") || l.includes("kebutuhan") || l.includes("snack")) return "is-kebutuhan";
    return "is-umum";
  }

  function cartTotals() {
    let qty = 0;
    let subtotal = 0;
    let totalHpp = 0;
    for (const item of state.cart) {
      qty += item.qty;
      const lineGross = item.qty * item.unitPrice;
      const lineNet = Math.max(0, lineGross - item.itemDiscount);
      subtotal += lineNet;
      totalHpp += item.qty * item.conv * item.costPrice;
    }
    const orderDisc = Math.min(Math.max(0, state.orderDiscount), subtotal);
    const total = Math.max(0, subtotal - orderDisc);
    return { qty, subtotal, orderDisc, total, totalHpp };
  }

  function usedBaseStockInCart(productId, excludeKey = null) {
    let used = 0;
    for (const item of state.cart) {
      if (item.productId === productId && item.key !== excludeKey) {
        used += item.qty * item.conv;
      }
    }
    return used;
  }

  function smartCashSuggestions(total) {
    if (total <= 0) return [0];
    const picks = [total];
    const candidates = [
      Math.ceil(total / 5000) * 5000,
      Math.ceil(total / 10000) * 10000,
      Math.ceil(total / 20000) * 20000,
      Math.ceil(total / 50000) * 50000,
      Math.ceil(total / 100000) * 100000,
      100000,
      200000
    ];
    for (const c of candidates) {
      if (c > total && !picks.includes(c)) {
        picks.push(c);
      }
      if (picks.length >= 4) break;
    }
    return picks;
  }

  function calcMonthlyProfit(monthOffset = 0) {
    // Month 0 = Des 2026 (live from state.transactions), Month -1 = Nov 2026 (baseline simulasi)
    if (monthOffset < 0) {
      return {
        label: "November 2026 (Simulasi)",
        trxCount: 2,
        gross: 214000,
        discount: 4000,
        hpp: 176000,
        netProfit: 34000,
        uncollectedDebt: state.kasbons.filter((k) => k.status === "BELUM_LUNAS").reduce((s, k) => s + (k.totalDebt - k.paidDebt), 0),
        weeks: [52000, 64000, 48000, 50000]
      };
    }
    const completed = state.transactions.filter((t) => t.status === "COMPLETED");
    const gross = completed.reduce((s, t) => s + t.gross, 0);
    const discount = completed.reduce((s, t) => s + t.discount, 0);
    const hpp = completed.reduce((s, t) => s + t.hpp, 0);
    const netProfit = gross - discount - hpp;
    const uncollectedDebt = state.kasbons
      .filter((k) => k.status === "BELUM_LUNAS")
      .reduce((s, k) => s + Math.max(0, k.totalDebt - k.paidDebt), 0);
    const weeks = [0, 0, 0, 0];
    for (const t of completed) {
      const idx = Math.max(0, Math.min(3, Number(t.weekIndex || 3)));
      weeks[idx] += t.total;
    }
    return {
      label: "Desember 2026 (Simulasi)",
      trxCount: completed.length,
      gross,
      discount,
      hpp,
      netProfit,
      uncollectedDebt,
      weeks
    };
  }

  function leftRight(left, right, width) {
    const gap = Math.max(1, width - left.length - right.length);
    return left + " ".repeat(gap) + right;
  }

  function buildReceiptText(trx) {
    const w = state.store.paperSize === 80 ? 48 : 32;
    const line = "-".repeat(w);
    const hdr = (state.store.header || state.store.name).toUpperCase();
    const ftr = state.store.footer || "Terima kasih telah berbelanja.";
    const rows = [
      state.store.showLogo ? "[ LOGO TOKO ]" : null,
      hdr,
      state.store.address,
      line,
      `No    : ${trx.invoiceNo}`,
      `Waktu : ${trx.dateLabel}`,
      `Kasir : ${trx.cashierName}`,
      `Bayar : ${trx.method}${trx.customerName ? " (" + trx.customerName + ")" : ""}`,
      line
    ].filter(Boolean);

    for (const it of trx.items) {
      rows.push(`${it.name} (${it.unit})`);
      rows.push(leftRight(`  ${it.qty} x ${rp(it.unitPrice)}`, rp(it.subtotal), w));
    }
    rows.push(line);
    if (trx.discount > 0) {
      rows.push(leftRight("Subtotal", rp(trx.gross), w));
      rows.push(leftRight("Diskon", "-" + rp(trx.discount), w));
    }
    rows.push(leftRight("TOTAL", rp(trx.total), w));
    if (trx.method === "TUNAI") {
      rows.push(leftRight("Tunai", rp(trx.paid), w));
      rows.push(leftRight("Kembali", rp(trx.change), w));
    }
    if (trx.status === "VOID") {
      rows.push(line);
      rows.push("** TRANSAKSI DIBATALKAN (VOID) **");
      rows.push("Alasan: " + trx.voidReason);
    }
    rows.push(line);
    rows.push(ftr);
    return rows.join("\n");
  }

  function renderStatePanel(container, kind, contextLabel) {
    if (kind === "loading") {
      container.innerHTML = `
        <div class="state-panel" role="status" aria-live="polite">
          <h3 class="state-title">Memuat ${esc(contextLabel)} lokal...</h3>
          <p class="state-desc">Membaca basis data SQLite v3 perangkat.</p>
          <div class="loading-bars" aria-hidden="true">
            <div class="loading-bar"></div>
            <div class="loading-bar short"></div>
            <div class="loading-bar"></div>
          </div>
        </div>
      `;
      return;
    }
    if (kind === "error") {
      container.innerHTML = `
        <div class="state-panel" role="alert">
          <h3 class="state-title">Gagal memuat ${esc(contextLabel)}</h3>
          <p class="state-desc">Simulasi kondisi galat baca SQLite lokal. Coba muat ulang data simulasi untuk kembali normal.</p>
          <button type="button" class="btn-amber-cta btn-compact" data-action="recover-state">Muat ulang data</button>
        </div>
      `;
      container.querySelector('[data-action="recover-state"]').addEventListener("click", () => {
        state.stateMode = "ready";
        $("selectStateMode").value = "ready";
        renderAll();
        showToast("Data simulasi dipulihkan.");
      });
      return;
    }
    container.innerHTML = `
      <div class="state-panel">
        <h3 class="state-title">Belum ada ${esc(contextLabel)}</h3>
        <p class="state-desc">Simulasi state kosong. Anda bisa kembali ke data simulasi untuk mencoba seluruh alur transaksi.</p>
        <button type="button" class="btn-tonal-indigo" data-action="recover-state">Tampilkan data simulasi</button>
      </div>
    `;
    container.querySelector('[data-action="recover-state"]').addEventListener("click", () => {
      state.stateMode = "ready";
      $("selectStateMode").value = "ready";
      renderAll();
    });
  }

  // =========================================================================
  // Modal Sheet Manager (dengan pemulihan fokus & Escape)
  // =========================================================================
  function openModal(title, renderFn, kind = "generic") {
    const backdrop = $("modalBackdrop");
    if (backdrop.hidden) {
      state.lastFocusedBeforeModal = document.activeElement;
    }
    state.activeModalKind = kind;
    $("modalTitle").textContent = title;
    const body = $("modalBody");
    body.innerHTML = "";
    renderFn(body);
    backdrop.hidden = false;
    $("btnCloseModal").focus();
  }

  function closeModal() {
    const backdrop = $("modalBackdrop");
    if (backdrop.hidden) return;
    backdrop.hidden = true;
    state.activeModalKind = null;
    $("modalBody").innerHTML = "";
    if (state.lastFocusedBeforeModal && typeof state.lastFocusedBeforeModal.focus === "function") {
      state.lastFocusedBeforeModal.focus();
    }
    state.lastFocusedBeforeModal = null;
  }

  // =========================================================================
  // Stage Controls & Shell Synchronization
  // =========================================================================
  function applyStageClasses() {
    document.body.classList.remove("vp-phone", "vp-tablet", "vp-wide", "text-normal", "text-large");
    document.body.classList.add("vp-" + state.viewport);
    document.body.classList.add("text-" + state.scale);

    document.querySelectorAll("[data-vp]").forEach((btn) => {
      const active = btn.dataset.vp === state.viewport;
      btn.classList.toggle("is-active", active);
      btn.setAttribute("aria-pressed", String(active));
    });
    document.querySelectorAll("[data-role]").forEach((btn) => {
      const active = btn.dataset.role === state.currentRole;
      btn.classList.toggle("is-active", active);
      btn.setAttribute("aria-pressed", String(active));
    });
    document.querySelectorAll("[data-route]").forEach((btn) => {
      const active = btn.dataset.route === state.route;
      btn.classList.toggle("is-active", active);
      btn.setAttribute("aria-pressed", String(active));
    });
    document.querySelectorAll("[data-scale]").forEach((btn) => {
      const active = btn.dataset.scale === state.scale;
      btn.classList.toggle("is-active", active);
      btn.setAttribute("aria-pressed", String(active));
    });
    $("btnProfilScaleNormal").classList.toggle("is-active", state.scale === "normal");
    $("btnProfilScaleNormal").setAttribute("aria-pressed", String(state.scale === "normal"));
    $("btnProfilScaleLarge").classList.toggle("is-active", state.scale === "large");
    $("btnProfilScaleLarge").setAttribute("aria-pressed", String(state.scale === "large"));
  }

  function renderRoutes() {
    $("screenSetup").hidden = state.route !== "setup";
    $("screenLogin").hidden = state.route !== "login";
    $("screenMain").hidden = state.route !== "main";

    if (state.route === "setup") {
      renderSetup();
    } else if (state.route === "login") {
      renderLogin();
    } else {
      renderShell();
    }
  }

  function renderShell() {
    // RBAC guard: Kasir tidak boleh membuka tab Profil
    const isMaster = state.currentRole === "MASTER";
    if (!isMaster && state.activeTab === "profil") {
      state.activeTab = "kasir";
    }
    $("railTabProfil").hidden = !isMaster;
    $("bottomTabProfil").hidden = !isMaster;

    const u = activeUser();
    const roleText = u.role === "MASTER" ? "Master" : "Kasir";
    const mono = initials(state.store.name);
    $("railMonogram").textContent = mono;
    $("topMonogram").textContent = mono;
    $("railStoreName").textContent = state.store.name;
    $("topStoreName").textContent = state.store.name;
    $("railRoleLabel").textContent = `${u.name} · ${roleText}`;
    $("topUserRole").textContent = `${u.name} · ${roleText}`;

    // Badge stok kritis/tipis di nav
    const lowCount = state.products.filter((p) => !p.archived && p.stockQty <= p.minStock).length;
    $("railLowBadge").hidden = lowCount === 0;
    $("railLowBadge").textContent = String(lowCount);
    $("bottomLowDot").hidden = lowCount === 0;
    $("bottomLowDot").textContent = String(lowCount);

    // Sync tombol nav aktif
    document.querySelectorAll(".rail-item, .bottom-nav-item").forEach((btn) => {
      const isAct = btn.dataset.tab === state.activeTab;
      btn.classList.toggle("is-active", isAct);
      if (isAct) btn.setAttribute("aria-current", "page");
      else btn.removeAttribute("aria-current");
    });

    // Tampilkan hanya panel tab aktif
    $("tabKasir").hidden = state.activeTab !== "kasir";
    $("tabBarang").hidden = state.activeTab !== "barang";
    $("tabTransaksi").hidden = state.activeTab !== "transaksi";
    $("tabProfil").hidden = state.activeTab !== "profil";

    // Tombol reset keranjang hanya tampil di tab Kasir saat keranjang terisi
    $("btnTopResetCart").hidden = !(state.activeTab === "kasir" && state.cart.length > 0);

    if (state.activeTab === "kasir") renderKasir();
    if (state.activeTab === "barang") renderBarang();
    if (state.activeTab === "transaksi") renderTransaksi();
    if (state.activeTab === "profil") renderProfil();
  }

  function renderAll() {
    applyStageClasses();
    renderRoutes();
  }

  // =========================================================================
  // LAYAR 0: Setup Wizard 3 Langkah
  // =========================================================================
  function updateSetupLivePreview() {
    const storeName = ($("setupStoreName").value || "").trim() || "Nama Toko Anda";
    const ownerName = ($("setupOwnerName").value || "").trim() || "Pemilik";
    const planLabel = state.setupPlan === "PRO" ? "Plan Pro (Multi-perangkat)" : "Plan Free (Lokal)";
    $("setupPrevMono").textContent = initials(storeName);
    $("setupPrevStore").textContent = storeName;
    $("setupPrevMeta").textContent = `Pemilik: ${ownerName} · ${planLabel}`;
  }

  function renderSetup() {
    const step = state.setupStep;
    $("setupStep1").hidden = step !== 1;
    $("setupStep2").hidden = step !== 2;
    $("setupStep3").hidden = step !== 3;
    $("btnSetupPrev").hidden = step === 1;
    $("btnSetupNext").hidden = step === 3;
    $("btnSetupFinish").hidden = step !== 3;
    $("setupError").hidden = true;

    $("setupStepper").querySelectorAll(".wizard-step").forEach((li) => {
      const num = Number(li.dataset.stepInd);
      li.classList.toggle("is-active", num === step);
      li.classList.toggle("is-done", num < step);
    });

    document.querySelectorAll(".plan-pick-card[data-setup-plan]").forEach((card) => {
      const sel = card.dataset.setupPlan === state.setupPlan;
      card.classList.toggle("is-selected", sel);
      card.setAttribute("aria-pressed", String(sel));
    });

    updateSetupLivePreview();
  }

  function validateSetupStep(step) {
    const errEl = $("setupError");
    errEl.hidden = true;
    if (step === 1) {
      const storeName = $("setupStoreName").value.trim();
      const ownerName = $("setupOwnerName").value.trim();
      const pin = $("setupMasterPin").value.trim();
      if (storeName.length < 2) {
        errEl.textContent = "Nama toko minimal 2 karakter.";
        errEl.hidden = false;
        return false;
      }
      if (ownerName.length < 2) {
        errEl.textContent = "Nama pemilik (Master) wajib diisi.";
        errEl.hidden = false;
        return false;
      }
      if (!/^\d{4}$/.test(pin)) {
        errEl.textContent = "PIN Master wajib tepat 4 digit angka.";
        errEl.hidden = false;
        return false;
      }
    }
    if (step === 2) {
      const q = $("setupQuestion").value.trim();
      const a = $("setupAnswer").value.trim();
      if (q.length < 4) {
        errEl.textContent = "Pertanyaan keamanan terlalu pendek.";
        errEl.hidden = false;
        return false;
      }
      if (a.length < 2) {
        errEl.textContent = "Jawaban pemulihan minimal 2 karakter.";
        errEl.hidden = false;
        return false;
      }
    }
    if (step === 3) {
      const cName = $("setupCashierName").value.trim();
      const cPin = $("setupCashierPin").value.trim();
      if ((cName && !cPin) || (!cName && cPin)) {
        errEl.textContent = "Lengkapi nama dan PIN 4 digit kasir, atau kosongkan keduanya.";
        errEl.hidden = false;
        return false;
      }
      if (cPin && !/^\d{4}$/.test(cPin)) {
        errEl.textContent = "PIN kasir wajib tepat 4 digit angka.";
        errEl.hidden = false;
        return false;
      }
    }
    return true;
  }

  function openSetupRestoreModal() {
    openModal("Pulihkan backup lokal JSON", (body) => {
      body.innerHTML = `
        <div class="stack-md">
          <p class="muted-note">Pilih berkas backup JSON KASA POS (skema DB v3) dari penyimpanan perangkat Anda, atau jalankan simulasi pemulihan data contoh.</p>
          <div class="field-row">
            <label class="field-label" for="setupRestoreFileInput">Berkas backup (.json)</label>
            <input id="setupRestoreFileInput" class="field-input" type="file" accept=".json,application/json">
          </div>
          <div id="setupRestoreErr" class="inline-alert is-danger" hidden role="alert"></div>
          <button type="button" id="btnSimulateRestoreNow" class="btn-amber-cta btn-block">Simulasikan pulihkan backup toko</button>
        </div>
      `;
      body.querySelector("#setupRestoreFileInput").addEventListener("change", (ev) => {
        const file = ev.target.files && ev.target.files[0];
        if (!file) return;
        const reader = new FileReader();
        reader.onload = () => {
          try {
            const parsed = JSON.parse(String(reader.result));
            if (!parsed.store || !Array.isArray(parsed.products)) {
              throw new Error("Format backup tidak sesuai skema DB v3.");
            }
            state.store = { ...state.store, ...parsed.store };
            state.products = parsed.products;
            if (Array.isArray(parsed.transactions)) state.transactions = parsed.transactions;
            if (Array.isArray(parsed.kasbons)) state.kasbons = parsed.kasbons;
            if (Array.isArray(parsed.auditLogs)) state.auditLogs = parsed.auditLogs;
            logDiag("BACKUP", `Restore dari ${file.name} berhasil`);
            closeModal();
            state.route = "main";
            state.currentRole = "MASTER";
            renderAll();
            showToast("Backup berhasil dipulihkan.");
          } catch (err) {
            const errEl = body.querySelector("#setupRestoreErr");
            errEl.textContent = err.message || "Gagal membaca berkas JSON.";
            errEl.hidden = false;
          }
        };
        reader.readAsText(file);
      });
      body.querySelector("#btnSimulateRestoreNow").addEventListener("click", () => {
        state = createInitialState();
        state.route = "main";
        state.currentRole = "MASTER";
        closeModal();
        renderAll();
        showToast("Backup simulasi berhasil dipulihkan.");
      });
    }, "restore");
  }

  // =========================================================================
  // LAYAR 1: Login PIN (Shift Handoff & Pemulihan Inline)
  // =========================================================================
  function getSelectedLoginUser() {
    const activeUsers = state.users.filter((u) => u.active);
    return activeUsers.find((u) => u.id === state.selectedLoginUserId) || activeUsers[0];
  }

  function renderLogin() {
    clearInterval(state.lockTimer);
    const activeUsers = state.users.filter((u) => u.active);
    const sel = getSelectedLoginUser();
    if (!sel) return;
    state.selectedLoginUserId = sel.id;

    $("loginMonogram").textContent = initials(state.store.name);
    $("loginStoreName").textContent = state.store.name;
    $("loginPlanMeta").textContent = `Offline (${state.store.plan === "PRO" ? "Plan Pro" : "Plan Free"}) · PIN simulasi: ${sel.pin}`;

    const listEl = $("loginAccountList");
    listEl.innerHTML = activeUsers.map((u) => {
      const isSel = u.id === sel.id;
      const isMaster = u.role === "MASTER";
      return `
        <button type="button" class="account-card ${isSel ? "is-selected" : ""}" role="radio" aria-checked="${isSel}" data-login-uid="${esc(u.id)}">
          <span class="account-avatar ${isMaster ? "is-master" : "is-kasir"}" aria-hidden="true">${esc(initials(u.name))}</span>
          <span class="account-meta">
            <span class="account-name">${esc(u.name)}</span>
            <span class="account-role ${isMaster ? "" : "is-kasir-role"}">${isMaster ? "Master" : "Kasir"}</span>
          </span>
        </button>
      `;
    }).join("");

    listEl.querySelectorAll("[data-login-uid]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.selectedLoginUserId = btn.dataset.loginUid;
        state.pinBuffer = "";
        state.loginRecoveryOpen = false;
        renderLogin();
      });
    });

    // Penjelasan ruang lingkup peran secara transparan
    if (sel.role === "MASTER") {
      $("loginRoleScopeTitle").textContent = "Hak akses Master (penuh)";
      $("loginRoleScopeDesc").textContent = "4 tab aktif: Kasir, Stok, Riwayat + Void, serta Meja Pemilik (Laba/Rugi & Backup).";
    } else {
      $("loginRoleScopeTitle").textContent = "Hak akses Kasir (dibatasi)";
      $("loginRoleScopeDesc").textContent = "3 tab aktif: Kasir, Stok, dan Riwayat baca-saja. Tanpa akses Void dan Profil Master.";
    }

    // Toggle panel PIN vs Recovery inline
    $("loginPinPanel").hidden = state.loginRecoveryOpen;
    $("loginRecoveryPanel").hidden = !state.loginRecoveryOpen;
    $("recQuestionLabel").innerHTML = `Pertanyaan: <strong>${esc(state.store.recoveryQuestion)}</strong>`;

    $("loginSelectedPrompt").textContent = `PIN ${sel.name.split(" ")[0]} (${sel.role === "MASTER" ? "Master" : "Kasir"})`;

    // Indikator 5 pip percobaan
    const remaining = Math.max(0, 5 - sel.failed);
    const meterEl = $("loginAttemptsMeter");
    meterEl.setAttribute("aria-label", `Sisa ${remaining} dari 5 percobaan PIN`);
    let pips = "";
    for (let i = 0; i < 5; i++) {
      pips += `<span class="attempt-pip ${i < sel.failed ? "is-used" : ""}" aria-hidden="true"></span>`;
    }
    meterEl.innerHTML = pips;

    // Update 4 slot PIN
    const slots = $("pinSlotRow").querySelectorAll(".pin-slot");
    slots.forEach((slot, idx) => {
      slot.classList.toggle("is-filled", idx < state.pinBuffer.length);
    });

    // Cek status lockout 30 detik
    const now = Date.now();
    const isLocked = sel.lockedUntil > now;
    const errBanner = $("loginErrorBanner");

    $("pinKeypad").querySelectorAll("button").forEach((btn) => {
      btn.disabled = isLocked;
    });

    if (isLocked) {
      const updateLockBanner = () => {
        const secs = Math.ceil((sel.lockedUntil - Date.now()) / 1000);
        if (secs <= 0) {
          clearInterval(state.lockTimer);
          sel.lockedUntil = 0;
          sel.failed = 0;
          renderLogin();
          return;
        }
        errBanner.textContent = `Terlalu banyak percobaan salah. Keypad dikunci ${secs} detik.`;
        errBanner.hidden = false;
      };
      updateLockBanner();
      state.lockTimer = setInterval(updateLockBanner, 500);
    } else if (sel.failed > 0) {
      errBanner.textContent = `PIN salah. Sisa ${5 - sel.failed} percobaan sebelum kunci 30 detik.`;
      errBanner.hidden = false;
    } else {
      errBanner.hidden = true;
    }
  }

  function handlePinDigit(digit) {
    if (state.route !== "login" || state.loginRecoveryOpen) return;
    const sel = getSelectedLoginUser();
    if (!sel || sel.lockedUntil > Date.now()) return;
    if (state.pinBuffer.length >= 4) return;
    state.pinBuffer += digit;
    renderLogin();

    if (state.pinBuffer.length === 4) {
      const entered = state.pinBuffer;
      setTimeout(() => {
        if (entered === sel.pin) {
          sel.failed = 0;
          sel.lockedUntil = 0;
          state.pinBuffer = "";
          state.currentRole = sel.role;
          state.route = "main";
          if (sel.role === "KASIR" && state.activeTab === "profil") {
            state.activeTab = "kasir";
          }
          logDiag("AUTH", `Login shift ${sel.name} (${sel.role})`);
          renderAll();
          showToast(`Masuk sebagai ${sel.name}.`);
        } else {
          sel.failed += 1;
          state.pinBuffer = "";
          if (sel.failed >= 5) {
            sel.lockedUntil = Date.now() + 30000;
            logDiag("AUTH", `Lockout 30 detik untuk ${sel.name}`, true);
          }
          renderLogin();
        }
      }, 120);
    }
  }

  // =========================================================================
  // TAB 1: MEJA KASIR CEPAT
  // =========================================================================
  function addToCart(product, unit) {
    const usedOther = usedBaseStockInCart(product.id);
    const availableBase = product.stockQty - usedOther;
    if (availableBase < unit.conv) {
      showToast(`Stok ${product.name} tidak cukup (tersisa ${Math.max(0, availableBase)} ${product.baseUnit}).`);
      return false;
    }
    const key = `${product.id}::${unit.id}`;
    const existing = state.cart.find((c) => c.key === key);
    if (existing) {
      existing.qty += 1;
    } else {
      state.cart.push({
        key,
        productId: product.id,
        unitId: unit.id,
        unitName: unit.name,
        conv: unit.conv,
        unitPrice: unit.price,
        costPrice: product.costPrice,
        qty: 1,
        itemDiscount: 0
      });
    }
    const totals = cartTotals();
    if (Number(state.paidInput || 0) < totals.total) {
      state.paidInput = String(totals.total);
    }
    renderKasir();
    $("btnTopResetCart").hidden = state.cart.length === 0;
    return true;
  }

  function updateCartQty(key, delta) {
    const idx = state.cart.findIndex((c) => c.key === key);
    if (idx === -1) return;
    const item = state.cart[idx];
    const nextQty = item.qty + delta;
    if (nextQty <= 0) {
      state.cart.splice(idx, 1);
      if (state.editingDiscKey === key) state.editingDiscKey = null;
    } else {
      const prod = getProduct(item.productId);
      const usedOther = usedBaseStockInCart(item.productId, key);
      if (prod && usedOther + nextQty * item.conv > prod.stockQty) {
        showToast(`Maksimum stok ${prod.name} tercapai (${prod.stockQty} ${prod.baseUnit}).`);
        return;
      }
      item.qty = nextQty;
      const maxDisc = item.qty * item.unitPrice;
      if (item.itemDiscount > maxDisc) item.itemDiscount = maxDisc;
    }
    const totals = cartTotals();
    if (totals.total === 0) {
      state.orderDiscount = 0;
      state.checkoutStage = "review";
    } else if (Number(state.paidInput || 0) < totals.total) {
      state.paidInput = String(totals.total);
    }
    renderKasir();
    $("btnTopResetCart").hidden = state.cart.length === 0;
    if (state.activeModalKind === "checkout") {
      if (state.cart.length === 0) closeModal();
      else openCheckoutModal(state.checkoutStage);
    }
  }

  function getFrequentProducts() {
    const score = {};
    for (const trx of state.transactions) {
      if (trx.status !== "COMPLETED") continue;
      for (const it of trx.items) {
        if (it.productId) {
          score[it.productId] = (score[it.productId] || 0) + it.qty;
        }
      }
    }
    return state.products
      .filter((p) => !p.archived && p.stockQty > 0)
      .sort((a, b) => (score[b.id] || 0) - (score[a.id] || 0))
      .slice(0, 4);
  }

  function renderKasir() {
    const listWrap = $("kasirListContainer");
    const catRow = $("kasirCategoryRow");
    const quickWrap = $("kasirQuickRailWrap");
    const quickRail = $("kasirQuickRail");

    if (state.stateMode !== "ready") {
      quickWrap.hidden = true;
      catRow.innerHTML = "";
      renderStatePanel(listWrap, state.stateMode, "katalog barang");
      $("phoneCartBar").hidden = true;
      renderCartPane($("tabletCartHost"), false);
      return;
    }

    // 1. Strip Sering Dibeli (tampil saat pencarian kosong)
    const query = state.kasirQuery.trim().toLowerCase();
    const frequent = getFrequentProducts();
    quickWrap.hidden = Boolean(query) || frequent.length === 0;
    quickRail.innerHTML = frequent.map((p) => {
      const baseUnit = p.units[0];
      return `
        <button type="button" class="quick-tile" data-quick-pid="${esc(p.id)}">
          <span class="quick-tile-name">${esc(p.name)}</span>
          <span class="quick-tile-foot">
            <span class="quick-tile-price tnum">${rp(baseUnit.price)}</span>
            <span class="quick-tile-plus" aria-hidden="true">+</span>
          </span>
        </button>
      `;
    }).join("");

    quickRail.querySelectorAll("[data-quick-pid]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const prod = getProduct(btn.dataset.quickPid);
        if (prod && addToCart(prod, prod.units[0])) {
          showToast(`+1 ${prod.name}`);
        }
      });
    });

    // 2. Kategori Chips
    const activeProds = state.products.filter((p) => !p.archived);
    const categories = ["Semua", ...new Set(activeProds.map((p) => p.category))];
    if (!categories.includes(state.kasirCategory)) state.kasirCategory = "Semua";

    catRow.innerHTML = categories.map((cat) => `
      <button type="button" class="ledger-chip ${cat === state.kasirCategory ? "is-selected" : ""}" data-kcat="${esc(cat)}">${esc(cat)}</button>
    `).join("");

    catRow.querySelectorAll("[data-kcat]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.kasirCategory = btn.dataset.kcat;
        renderKasir();
      });
    });

    // 3. Katalog Buku Kas (Auto-hide stok 0 saat search kosong, muncul dengan cap Habis saat dicari)
    const filtered = activeProds.filter((p) => {
      if (state.kasirCategory !== "Semua" && p.category !== state.kasirCategory) return false;
      if (query) {
        const hay = `${p.name} ${p.barcode} ${p.category}`.toLowerCase();
        return hay.includes(query);
      }
      return p.stockQty > 0;
    });

    if (filtered.length === 0) {
      listWrap.innerHTML = `
        <div class="state-panel" style="border:0;">
          <h3 class="state-title">Barang tidak ditemukan</h3>
          <p class="state-desc">${query ? `Tidak ada produk cocok dengan "${esc(state.kasirQuery)}".` : "Tidak ada produk tersedia di kategori ini."}</p>
          ${query ? '<button type="button" class="btn-outline btn-compact" id="btnClearKasirSearch">Hapus pencarian</button>' : ""}
        </div>
      `;
      const clr = listWrap.querySelector("#btnClearKasirSearch");
      if (clr) {
        clr.addEventListener("click", () => {
          state.kasirQuery = "";
          $("kasirSearchInput").value = "";
          renderKasir();
        });
      }
    } else {
      listWrap.innerHTML = filtered.map((p) => {
        const isOut = p.stockQty <= 0;
        const isLow = p.stockQty > 0 && p.stockQty <= p.minStock;
        const stockStamp = isOut
          ? `<span class="stamp-tag is-red">Habis</span>`
          : isLow
            ? `<span class="stamp-tag is-amber tnum">Sisa ${p.stockQty} ${esc(p.baseUnit)}</span>`
            : `<span class="stamp-tag is-muted tnum">Stok ${p.stockQty} ${esc(p.baseUnit)}</span>`;

        const multiUnit = p.units.length > 1;
        const baseCartKey = `${p.id}::${p.units[0].id}`;
        const baseCartItem = state.cart.find((c) => c.key === baseCartKey);
        const usedBase = usedBaseStockInCart(p.id);
        const availBase = Math.max(0, p.stockQty - usedBase);

        let rightControl = "";
        if (isOut) {
          rightControl = `<button type="button" class="btn-outline btn-sm" disabled>Habis</button>`;
        } else if (!multiUnit) {
          if (baseCartItem) {
            rightControl = `
              <div class="inline-stepper" role="group" aria-label="Jumlah ${esc(p.name)}">
                <button type="button" class="step-btn" data-step-key="${esc(baseCartKey)}" data-delta="-1" aria-label="Kurangi ${esc(p.name)}">−</button>
                <span class="step-qty tnum">${baseCartItem.qty}</span>
                <button type="button" class="step-btn is-plus" data-step-key="${esc(baseCartKey)}" data-delta="1" aria-label="Tambah ${esc(p.name)}">+</button>
              </div>
            `;
          } else {
            rightControl = `<button type="button" class="btn-tonal-indigo" data-add-pid="${esc(p.id)}" data-add-uid="${esc(p.units[0].id)}">+ Tambah</button>`;
          }
        } else {
          const totalInCartUnits = state.cart.filter((c) => c.productId === p.id).reduce((s, c) => s + c.qty, 0);
          rightControl = totalInCartUnits > 0
            ? `<span class="stamp-tag is-indigo tnum">${totalInCartUnits} di nota</span>`
            : `<span class="stamp-tag is-muted">Multi-satuan</span>`;
        }

        const unitBarHtml = (!isOut && multiUnit)
          ? `<div class="inline-unit-bar">
              ${p.units.map((u) => {
                const key = `${p.id}::${u.id}`;
                const inCart = state.cart.find((c) => c.key === key);
                const canAdd = availBase >= u.conv;
                const convTxt = u.conv > 1 ? ` (${u.conv})` : "";
                return `
                  <button type="button" class="unit-pill-btn tnum" data-add-pid="${esc(p.id)}" data-add-uid="${esc(u.id)}" ${canAdd ? "" : "disabled"}>
                    <span>+ ${esc(u.name)}${convTxt}</span>
                    <strong>${rp(u.price)}</strong>
                    ${inCart ? `<span class="stamp-tag is-indigo">${inCart.qty}</span>` : ""}
                  </button>
                `;
              }).join("")}
            </div>`
          : "";

        return `
          <div class="ledger-product-row">
            <div class="prod-main-line">
              <span class="cat-marker ${catMarkerClass(p.category)}" title="Kategori ${esc(p.category)}" aria-hidden="true"></span>
              <div class="prod-info">
                <div class="prod-title-row">
                  <span class="prod-name">${esc(p.name)}</span>
                </div>
                <div class="prod-price-stock">
                  <span class="prod-price tnum">${rp(p.sellPrice)}/${esc(p.baseUnit)}</span>
                  ${stockStamp}
                </div>
              </div>
              <div class="prod-action">${rightControl}</div>
            </div>
            ${unitBarHtml}
          </div>
        `;
      }).join("");

      listWrap.querySelectorAll("[data-add-pid]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const prod = getProduct(btn.dataset.addPid);
          const unit = prod && prod.units.find((u) => u.id === btn.dataset.addUid);
          if (prod && unit && addToCart(prod, unit)) {
            showToast(`+1 ${prod.name} (${unit.name})`);
          }
        });
      });

      listWrap.querySelectorAll("[data-step-key]").forEach((btn) => {
        btn.addEventListener("click", () => {
          updateCartQty(btn.dataset.stepKey, Number(btn.dataset.delta));
        });
      });
    }

    // 4. Sinkronisasi Slip Belanja Ponsel & Kertas Nota Tablet/Lebar
    const totals = cartTotals();
    const phoneBar = $("phoneCartBar");
    phoneBar.hidden = totals.qty === 0;
    $("phoneCartBadge").textContent = `${totals.qty} item · Tinjau`;
    $("phoneCartTotal").textContent = rp(totals.total);

    renderCartPane($("tabletCartHost"), false);
  }

  function renderCartPane(host, inModal) {
    if (!host) return;
    const totals = cartTotals();

    if (state.cart.length === 0) {
      host.innerHTML = `
        <div class="nota-paper-head">
          <strong>Kertas nota live</strong>
          <span class="stamp-tag is-muted">Kosong</span>
        </div>
        <div class="cart-pane-body">
          <div class="state-panel">
            <h3 class="state-title">Slip belanja masih kosong</h3>
            <p class="state-desc">Ketuk item di strip Sering dibeli, pilih satuan di katalog, atau pindai barcode.</p>
          </div>
        </div>
      `;
      return;
    }

    const stage = state.checkoutStage;
    const headerHtml = inModal ? "" : `
      <div class="nota-paper-head">
        <div>
          <strong>Kertas nota live</strong>
          <div class="muted-note tnum">${totals.qty} item · Total ${rp(totals.total)}</div>
        </div>
        <button type="button" class="btn-outline btn-sm" data-cart-clear>Kosongkan</button>
      </div>
    `;

    const tabsHtml = `
      <div class="nota-tabs">
        <button type="button" class="seg-btn ${stage === "review" ? "is-active" : ""}" data-stage="review">1. Tinjau item (${totals.qty})</button>
        <button type="button" class="seg-btn ${stage === "pay" ? "is-active" : ""}" data-stage="pay">2. Bayar</button>
      </div>
    `;

    let bodyHtml = "";
    if (stage === "review") {
      const itemsHtml = state.cart.map((item) => {
        const prod = getProduct(item.productId);
        const lineGross = item.qty * item.unitPrice;
        const lineNet = Math.max(0, lineGross - item.itemDiscount);
        const isEditingDisc = state.editingDiscKey === item.key;

        return `
          <div class="cart-item-row">
            <div class="cart-item-top">
              <div>
                <div class="cart-item-name">${esc(prod ? prod.name : item.productId)}</div>
                <div class="cart-item-sub tnum">${esc(item.unitName)} · ${rp(item.unitPrice)}${item.itemDiscount > 0 ? ` · Diskon -${rp(item.itemDiscount)}` : ""}</div>
              </div>
              <div class="cart-item-line-total tnum">${rp(lineNet)}</div>
            </div>
            <div class="cart-item-controls">
              <div class="inline-stepper" role="group" aria-label="Ubah jumlah">
                <button type="button" class="step-btn" data-cstep="${esc(item.key)}" data-cdelta="-1" aria-label="Kurangi jumlah">−</button>
                <span class="step-qty tnum">${item.qty}</span>
                <button type="button" class="step-btn is-plus" data-cstep="${esc(item.key)}" data-cdelta="1" aria-label="Tambah jumlah">+</button>
              </div>
              <div class="row-wrap">
                <button type="button" class="btn-outline btn-sm" data-toggle-disc="${esc(item.key)}">${isEditingDisc ? "Tutup" : "Diskon"}</button>
                <button type="button" class="btn-danger-soft btn-sm" data-remove-item="${esc(item.key)}">Hapus</button>
              </div>
            </div>
            ${isEditingDisc ? `
              <div class="inline-disc-editor">
                <label class="sr-only" for="${inModal ? "m" : "p"}_discInput_${esc(item.key)}">Diskon item Rupiah</label>
                <input id="${inModal ? "m" : "p"}_discInput_${esc(item.key)}" class="field-input tnum" type="number" min="0" max="${lineGross}" step="500" value="${item.itemDiscount}" placeholder="Diskon Rp">
                <button type="button" class="btn-indigo-primary btn-sm" data-apply-disc="${esc(item.key)}">Terapkan</button>
              </div>
            ` : ""}
          </div>
        `;
      }).join("");

      bodyHtml = `
        <div class="cart-pane-body">
          ${itemsHtml}
          <div class="ledger-card">
            <div class="field-row">
              <label class="field-label" for="${inModal ? "modalOrderDisc" : "paneOrderDisc"}">Diskon seluruh nota (Rp)</label>
              <input id="${inModal ? "modalOrderDisc" : "paneOrderDisc"}" class="field-input tnum" type="number" min="0" max="${totals.subtotal}" step="500" value="${state.orderDiscount}">
            </div>
          </div>
          <div class="total-slip-box">
            <div class="slip-line"><span>Subtotal item</span><span class="tnum">${rp(totals.subtotal)}</span></div>
            ${totals.orderDisc > 0 ? `<div class="slip-line"><span>Diskon nota</span><span class="tnum">-${rp(totals.orderDisc)}</span></div>` : ""}
            <div class="slip-line is-grand">
              <span>Total tagihan</span>
              <span class="slip-grand-amount tnum">${rp(totals.total)}</span>
            </div>
          </div>
          <div class="row-wrap">
            ${inModal ? '<button type="button" class="btn-outline" data-cart-clear>Kosongkan</button>' : ""}
            <button type="button" class="btn-amber-cta" style="flex:1;" data-goto-pay>Lanjut bayar →</button>
          </div>
        </div>
      `;
    } else {
      // Stage 2: Bayar Cepat
      const suggestions = smartCashSuggestions(totals.total);
      const paidVal = Math.max(0, Math.round(Number(state.paidInput) || 0));
      const diff = paidVal - totals.total;

      let methodBody = "";
      if (state.payMethod === "TUNAI") {
        methodBody = `
          <div class="ledger-card stack-sm">
            <div class="field-row">
              <label class="field-label" for="${inModal ? "modalPaidInput" : "panePaidInput"}">Uang diterima (Rp)</label>
              <input id="${inModal ? "modalPaidInput" : "panePaidInput"}" class="field-input tnum" type="number" inputmode="numeric" min="0" step="500" value="${esc(state.paidInput)}">
            </div>
            <div class="chip-row" role="group" aria-label="Saran nominal uang tunai">
              ${suggestions.map((amt, i) => `
                <button type="button" class="ledger-chip tnum ${paidVal === amt ? "is-selected" : ""}" data-cash-pick="${amt}">
                  ${i === 0 ? `Pas (${rp(amt)})` : rp(amt)}
                </button>
              `).join("")}
            </div>
            <div class="inline-alert ${diff >= 0 ? "is-success" : "is-danger"} tnum">
              ${diff >= 0 ? `Kembalian: ${rp(diff)}` : `Kurang bayar: ${rp(Math.abs(diff))}`}
            </div>
          </div>
        `;
      } else if (state.payMethod === "TRANSFER") {
        methodBody = `
          <div class="ledger-card">
            <p class="muted-note">Pastikan bukti transfer bank senilai <strong class="tnum">${rp(totals.total)}</strong> sudah diterima sebelum menekan tombol selesai.</p>
          </div>
        `;
      } else if (state.payMethod === "QRIS") {
        methodBody = `
          <div class="qris-box-dark">
            <svg class="qris-placeholder-svg" viewBox="0 0 64 64" fill="currentColor" aria-label="Kode QRIS statis toko">
              <rect x="4" y="4" width="18" height="18" rx="2"/><rect x="8" y="8" width="10" height="10" fill="#FFFFFF"/><rect x="11" y="11" width="4" height="4"/>
              <rect x="42" y="4" width="18" height="18" rx="2"/><rect x="46" y="8" width="10" height="10" fill="#FFFFFF"/><rect x="49" y="11" width="4" height="4"/>
              <rect x="4" y="42" width="18" height="18" rx="2"/><rect x="8" y="46" width="10" height="10" fill="#FFFFFF"/><rect x="11" y="49" width="4" height="4"/>
              <rect x="28" y="8" width="6" height="6"/><rect x="28" y="20" width="8" height="8"/><rect x="26" y="34" width="10" height="6"/>
              <rect x="42" y="28" width="8" height="8"/><rect x="52" y="38" width="8" height="8"/><rect x="38" y="46" width="10" height="10"/>
              <rect x="26" y="50" width="8" height="8"/>
            </svg>
            <strong>QRIS Statis: ${esc(state.store.name)}</strong>
            <span class="tnum" style="color:var(--amber-on-dark);font-weight:800;">Tagihan: ${rp(totals.total)}</span>
          </div>
        `;
      } else {
        methodBody = `
          <div class="ledger-card stack-sm">
            <div class="field-row">
              <label class="field-label" for="${inModal ? "mKasbonName" : "pKasbonName"}">Nama pelanggan kasbon (wajib)</label>
              <input id="${inModal ? "mKasbonName" : "pKasbonName"}" class="field-input" type="text" value="${esc(state.kasbonDraft.name)}" placeholder="Contoh: Pak Budi">
            </div>
            <div class="field-row">
              <label class="field-label" for="${inModal ? "mKasbonPhone" : "pKasbonPhone"}">Nomor WhatsApp (opsional)</label>
              <input id="${inModal ? "mKasbonPhone" : "pKasbonPhone"}" class="field-input" type="tel" value="${esc(state.kasbonDraft.phone)}" placeholder="08xx-xxxx-xxxx">
            </div>
          </div>
        `;
      }

      const canSubmit = state.payMethod !== "TUNAI" || diff >= 0;
      bodyHtml = `
        <div class="cart-pane-body">
          <div class="total-slip-box">
            <div class="slip-line"><span>${totals.qty} item di nota</span><button type="button" class="btn-dark-pill" data-stage="review">Ubah item</button></div>
            <div class="slip-line is-grand">
              <span>Total bayar</span>
              <span class="slip-grand-amount tnum">${rp(totals.total)}</span>
            </div>
          </div>

          <div class="pay-method-pills" role="radiogroup" aria-label="Metode pembayaran">
            ${["TUNAI", "TRANSFER", "QRIS", "KASBON"].map((m) => `
              <button type="button" class="pay-pill-btn ${state.payMethod === m ? "is-active" : ""}" role="radio" aria-checked="${state.payMethod === m}" data-pay-method="${m}">
                ${m === "TUNAI" ? "Tunai" : m === "TRANSFER" ? "Transfer" : m === "QRIS" ? "QRIS" : "Kasbon"}
              </button>
            `).join("")}
          </div>

          ${methodBody}
          <div id="${inModal ? "modalPayErr" : "panePayErr"}" class="inline-alert is-danger" hidden role="alert"></div>
          <button type="button" class="btn-amber-cta btn-block" data-complete-checkout ${canSubmit ? "" : "disabled"}>Selesaikan &amp; cetak struk</button>
        </div>
      `;
    }

    host.innerHTML = headerHtml + tabsHtml + bodyHtml;

    // Bind events
    const clearBtn = host.querySelector("[data-cart-clear]");
    if (clearBtn) {
      clearBtn.addEventListener("click", () => {
        state.cart = [];
        state.orderDiscount = 0;
        state.editingDiscKey = null;
        state.checkoutStage = "review";
        if (inModal) closeModal();
        renderKasir();
        $("btnTopResetCart").hidden = true;
        showToast("Slip belanja dikosongkan.");
      });
    }

    host.querySelectorAll("[data-stage]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.checkoutStage = btn.dataset.stage;
        if (state.checkoutStage === "pay") {
          const t = cartTotals().total;
          if (Number(state.paidInput || 0) < t) state.paidInput = String(t);
        }
        renderCartPane(host, inModal);
      });
    });

    const gotoPay = host.querySelector("[data-goto-pay]");
    if (gotoPay) {
      gotoPay.addEventListener("click", () => {
        state.checkoutStage = "pay";
        const t = cartTotals().total;
        if (Number(state.paidInput || 0) < t) state.paidInput = String(t);
        renderCartPane(host, inModal);
      });
    }

    host.querySelectorAll("[data-cstep]").forEach((btn) => {
      btn.addEventListener("click", () => updateCartQty(btn.dataset.cstep, Number(btn.dataset.cdelta)));
    });

    host.querySelectorAll("[data-remove-item]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const key = btn.dataset.removeItem;
        const it = state.cart.find((c) => c.key === key);
        if (it) updateCartQty(key, -it.qty);
      });
    });

    host.querySelectorAll("[data-toggle-disc]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const key = btn.dataset.toggleDisc;
        state.editingDiscKey = state.editingDiscKey === key ? null : key;
        renderCartPane(host, inModal);
      });
    });

    host.querySelectorAll("[data-apply-disc]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const key = btn.dataset.applyDisc;
        const input = host.querySelector(`#${inModal ? "m" : "p"}_discInput_${escSel(key)}`);
        const it = state.cart.find((c) => c.key === key);
        if (it && input) {
          const val = Math.max(0, Math.min(it.qty * it.unitPrice, Math.round(Number(input.value) || 0)));
          it.itemDiscount = val;
          state.editingDiscKey = null;
          renderKasir();
          if (inModal) renderCartPane(host, true);
          showToast(val > 0 ? `Diskon item ${rp(val)} diterapkan.` : "Diskon item dihapus.");
        }
      });
    });

    const orderDiscEl = host.querySelector(inModal ? "#modalOrderDisc" : "#paneOrderDisc");
    if (orderDiscEl) {
      orderDiscEl.addEventListener("change", () => {
        state.orderDiscount = Math.max(0, Math.round(Number(orderDiscEl.value) || 0));
        renderKasir();
        if (inModal) renderCartPane(host, true);
      });
    }

    host.querySelectorAll("[data-pay-method]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.payMethod = btn.dataset.payMethod;
        renderCartPane(host, inModal);
      });
    });

    const paidInputEl = host.querySelector(inModal ? "#modalPaidInput" : "#panePaidInput");
    if (paidInputEl) {
      paidInputEl.addEventListener("input", () => {
        state.paidInput = paidInputEl.value;
        // Update alert & submit disabled without losing input focus
        const paidVal = Math.max(0, Math.round(Number(state.paidInput) || 0));
        const d = paidVal - cartTotals().total;
        const alertEl = host.querySelector(".inline-alert");
        if (alertEl) {
          alertEl.className = `inline-alert ${d >= 0 ? "is-success" : "is-danger"} tnum`;
          alertEl.textContent = d >= 0 ? `Kembalian: ${rp(d)}` : `Kurang bayar: ${rp(Math.abs(d))}`;
        }
        const submitBtn = host.querySelector("[data-complete-checkout]");
        if (submitBtn) submitBtn.disabled = d < 0;
      });
    }

    host.querySelectorAll("[data-cash-pick]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.paidInput = btn.dataset.cashPick;
        renderCartPane(host, inModal);
      });
    });

    const kName = host.querySelector(inModal ? "#mKasbonName" : "#pKasbonName");
    if (kName) kName.addEventListener("input", () => { state.kasbonDraft.name = kName.value; });
    const kPhone = host.querySelector(inModal ? "#mKasbonPhone" : "#pKasbonPhone");
    if (kPhone) kPhone.addEventListener("input", () => { state.kasbonDraft.phone = kPhone.value; });

    const completeBtn = host.querySelector("[data-complete-checkout]");
    if (completeBtn) {
      completeBtn.addEventListener("click", () => {
        const errEl = host.querySelector(inModal ? "#modalPayErr" : "#panePayErr");
        executeAcidCheckout(errEl);
      });
    }
  }

  function openCheckoutModal(stage) {
    state.checkoutStage = stage;
    const totals = cartTotals();
    if (stage === "pay" && Number(state.paidInput || 0) < totals.total) {
      state.paidInput = String(totals.total);
    }
    openModal(stage === "pay" ? "Pembayaran cepat" : "Tinjau slip belanja", (body) => {
      renderCartPane(body, true);
    }, "checkout");
  }

  function executeAcidCheckout(errEl) {
    if (errEl) errEl.hidden = true;
    const totals = cartTotals();
    if (state.cart.length === 0) return;

    const paid = state.payMethod === "TUNAI" ? Math.round(Number(state.paidInput) || 0) : totals.total;
    if (state.payMethod === "TUNAI" && paid < totals.total) {
      if (errEl) {
        errEl.textContent = `Uang tunai kurang ${rp(totals.total - paid)}.`;
        errEl.hidden = false;
      }
      return;
    }

    if (state.payMethod === "KASBON" && state.kasbonDraft.name.trim().length < 2) {
      if (errEl) {
        errEl.textContent = "Nama pelanggan kasbon wajib diisi minimal 2 karakter.";
        errEl.hidden = false;
      }
      return;
    }

    // 1. Validasi stok atomik sebelum mutasi apa pun
    for (const item of state.cart) {
      const prod = getProduct(item.productId);
      const needed = item.qty * item.conv;
      if (!prod || prod.stockQty < needed) {
        if (errEl) {
          errEl.textContent = `Stok ${prod ? prod.name : "produk"} tidak mencukupi untuk checkout.`;
          errEl.hidden = false;
        }
        return;
      }
    }

    // 2. Kurangi stok dalam satuan dasar
    let totalDeducted = 0;
    const trxItems = [];
    for (const item of state.cart) {
      const prod = getProduct(item.productId);
      const needed = item.qty * item.conv;
      prod.stockQty -= needed;
      totalDeducted += needed;
      trxItems.push({
        productId: prod.id,
        conv: item.conv,
        name: prod.name,
        unit: item.unitName,
        qty: item.qty,
        unitPrice: item.unitPrice,
        subtotal: Math.max(0, item.qty * item.unitPrice - item.itemDiscount)
      });
    }

    // 3. Catat transaksi & HPP Snapshot
    const seq = String(state.invoiceSeq++).padStart(4, "0");
    const invoiceNo = `NATA-${state.store.deviceCode}-20261228-${seq}`;
    const u = activeUser();
    const trx = {
      id: "t" + Date.now(),
      invoiceNo,
      dateLabel: nowShortDate(),
      bucket: "TODAY",
      weekIndex: 3,
      cashierName: u.name,
      method: state.payMethod,
      status: "COMPLETED",
      customerName: state.payMethod === "KASBON" ? state.kasbonDraft.name.trim() : "",
      gross: totals.subtotal,
      discount: totals.orderDisc,
      hpp: totals.totalHpp,
      total: totals.total,
      paid,
      change: state.payMethod === "TUNAI" ? Math.max(0, paid - totals.total) : 0,
      items: trxItems,
      voidReason: "",
      voidBy: ""
    };
    state.transactions.unshift(trx);
    state.selectedTrxId = trx.id;

    // 4. Bila kasbon, buat entri buku kasbon
    if (state.payMethod === "KASBON") {
      const kb = {
        id: "k" + Date.now(),
        trxId: trx.id,
        invoiceNo,
        dateLabel: trx.dateLabel,
        customerName: state.kasbonDraft.name.trim(),
        phone: state.kasbonDraft.phone.trim() || "-",
        totalDebt: trx.total,
        paidDebt: 0,
        status: "BELUM_LUNAS",
        payments: []
      };
      state.kasbons.unshift(kb);
      state.selectedKasbonId = kb.id;
    }

    // 5. Catat Audit Log BR-02
    state.auditLogs.unshift({
      at: trx.dateLabel,
      action: "SALE",
      role: state.currentRole,
      delta: -totalDeducted,
      product: trxItems.map((i) => i.name).slice(0, 2).join(", "),
      note: `Checkout ${invoiceNo} (${trx.method})`
    });
    logDiag("CHECKOUT", `Transaksi ${invoiceNo} senilai ${rp(trx.total)} selesai`);

    // 6. Reset keranjang dan tampilkan struk thermal
    state.cart = [];
    state.orderDiscount = 0;
    state.editingDiscKey = null;
    state.checkoutStage = "review";
    state.kasbonDraft = { name: "", phone: "", address: "" };
    state.paidInput = "";

    closeModal();
    renderShell();
    openReceiptModal(trx);
  }

  function openReceiptModal(trx) {
    openModal("Struk transaksi thermal", (body) => {
      const renderBody = () => {
        const text = buildReceiptText(trx);
        const is80 = state.store.paperSize === 80;
        body.innerHTML = `
          <div class="row-between">
            <span class="muted-note">Ukuran kertas thermal</span>
            <div class="segmented-mini" role="group" aria-label="Pilih ukuran kertas struk">
              <button type="button" class="seg-mini-btn ${!is80 ? "is-active" : ""}" data-rsize="58">58mm</button>
              <button type="button" class="seg-mini-btn ${is80 ? "is-active" : ""}" data-rsize="80">80mm</button>
            </div>
          </div>
          <div class="receipt-wrap ${is80 ? "is-80mm" : ""}">
            <div class="receipt-zigzag-top" aria-hidden="true"></div>
            <pre class="receipt-paper">${esc(text)}</pre>
            <div class="receipt-zigzag-bottom" aria-hidden="true"></div>
          </div>
          <div class="field-grid-2">
            <button type="button" class="btn-indigo-primary" id="btnPrintEscPos">Cetak ESC/POS</button>
            <button type="button" class="btn-tonal-indigo" id="btnCopyReceiptWa">Salin nota WA</button>
          </div>
          <button type="button" class="btn-amber-cta btn-block" id="btnDoneReceipt">Transaksi berikutnya</button>
        `;
        body.querySelectorAll("[data-rsize]").forEach((btn) => {
          btn.addEventListener("click", () => {
            state.store.paperSize = Number(btn.dataset.rsize);
            renderBody();
          });
        });
        body.querySelector("#btnPrintEscPos").addEventListener("click", () => {
          logDiag("PRINT", `Kirim ESC/POS ${state.store.paperSize}mm ke ${state.store.savedPrinterName}`);
          showToast(`Cetak dikirim ke ${state.store.savedPrinterName}.`);
        });
        body.querySelector("#btnCopyReceiptWa").addEventListener("click", () => {
          copyText(text, "Teks nota disalin untuk WhatsApp.");
        });
        body.querySelector("#btnDoneReceipt").addEventListener("click", closeModal);
      };
      renderBody();
    }, "receipt");
  }

  function openScannerModal() {
    openModal("Scanner barcode (jeda 2 detik)", (body) => {
      const renderScanner = (statusHtml = "") => {
        const totals = cartTotals();
        const activeProds = state.products.filter((p) => !p.archived && p.stockQty > 0);
        body.innerHTML = `
          <div class="scanner-viewfinder">
            <div class="scanner-reticle">
              <strong style="font-size:14px;">Arahkan barcode ke kotak pindai</strong>
              <span style="font-size:12px;color:var(--slate-on-dark);">Anti-dobel-scan aktif 2 detik per kode (FR-05)</span>
            </div>
            <div class="row-between">
              <span style="font-size:12px;color:var(--slate-on-dark);">Keranjang aktif</span>
              <strong class="tnum" style="color:var(--amber-on-dark);">${totals.qty} item · ${rp(totals.total)}</strong>
            </div>
          </div>
          ${statusHtml}
          <div class="field-row">
            <label class="field-label" for="manualBarcodeInput">Atau ketik / pindai HID barcode lalu Enter</label>
            <div class="row-wrap">
              <input id="manualBarcodeInput" class="field-input mono" style="flex:1;" type="text" placeholder="899...">
              <button type="button" class="btn-indigo-primary btn-compact" id="btnSubmitManualBarcode">Pindai</button>
            </div>
          </div>
          <div class="stack-sm">
            <span class="field-label">Simulasi tembak barcode barang:</span>
            <div class="chip-row">
              ${activeProds.map((p) => `
                <button type="button" class="ledger-chip mono" data-sim-code="${esc(p.barcode)}">${esc(p.name.split(" ")[0])} (${esc(p.barcode.slice(-4))})</button>
              `).join("")}
            </div>
          </div>
        `;

        const processCode = (code) => {
          const clean = (code || "").trim();
          if (!clean) return;
          const now = Date.now();
          if (state.lastScan.code === clean && now - state.lastScan.at < 2000) {
            const left = ((2000 - (now - state.lastScan.at)) / 1000).toFixed(1);
            renderScanner(`<div class="inline-alert is-warning">Anti-dobel-scan (FR-05): tunggu ${left} detik untuk memindai kode ${esc(clean)} lagi.</div>`);
            return;
          }
          const prod = state.products.find((p) => !p.archived && p.barcode === clean);
          if (!prod) {
            renderScanner(`<div class="inline-alert is-danger">Barcode ${esc(clean)} tidak ditemukan di database lokal.</div>`);
            return;
          }
          if (prod.stockQty <= 0) {
            renderScanner(`<div class="inline-alert is-danger">${esc(prod.name)} sedang habis (stok 0).</div>`);
            return;
          }
          state.lastScan = { code: clean, at: now };
          if (addToCart(prod, prod.units[0])) {
            renderScanner(`<div class="inline-alert is-success">Berhasil memindai: +1 ${esc(prod.name)} (${rp(prod.sellPrice)}).</div>`);
          }
        };

        body.querySelectorAll("[data-sim-code]").forEach((btn) => {
          btn.addEventListener("click", () => processCode(btn.dataset.simCode));
        });
        const inputEl = body.querySelector("#manualBarcodeInput");
        body.querySelector("#btnSubmitManualBarcode").addEventListener("click", () => processCode(inputEl.value));
        inputEl.addEventListener("keydown", (ev) => {
          if (ev.key === "Enter") {
            ev.preventDefault();
            processCode(inputEl.value);
          }
        });
      };
      renderScanner();
    }, "scanner");
  }

  // =========================================================================
  // TAB 2: BUKU STOK (EXCEPTION-FIRST + EXPANDABLE ROWS)
  // =========================================================================
  function renderBarang() {
    const triageEl = $("barangTriageStrip");
    const listEl = $("barangListContainer");

    if (state.stateMode !== "ready") {
      triageEl.innerHTML = "";
      renderStatePanel(listEl, state.stateMode, "daftar stok barang");
      return;
    }

    const activeProds = state.products.filter((p) => !p.archived);
    const archivedProds = state.products.filter((p) => p.archived);
    const emptyCount = activeProds.filter((p) => p.stockQty === 0).length;
    const lowCount = activeProds.filter((p) => p.stockQty > 0 && p.stockQty <= p.minStock).length;
    const expCount = activeProds.filter((p) => isExpiringSoon(p.expiredDate)).length;
    const needRestock = emptyCount + lowCount;

    $("barangSummaryText").textContent = `${activeProds.length} produk aktif · ${needRestock} perlu kulakan${archivedProds.length ? ` · ${archivedProds.length} arsip` : ""}`;
    $("kulakanBtnLabel").textContent = needRestock > 0 ? `Kulakan (${needRestock})` : "Kulakan";

    // Baris 4 kartu triase pengecualian
    const triages = [
      { key: "EMPTY", label: "Habis", count: emptyCount, cls: emptyCount > 0 ? "is-urgent" : "" },
      { key: "LOW", label: "Tipis", count: lowCount, cls: lowCount > 0 ? "is-warn" : "" },
      { key: "EXPIRING", label: "Expired", count: expCount, cls: expCount > 0 ? "is-warn" : "" },
      { key: "ALL", label: "Aktif", count: activeProds.length, cls: "" }
    ];

    triageEl.innerHTML = triages.map((t) => `
      <button type="button" class="triage-pill ${t.cls} ${state.barangFilter === t.key ? "is-active" : ""}" data-bfilter="${t.key}">
        <strong class="tnum">${t.count}</strong>
        <span>${t.label}</span>
      </button>
    `).join("");

    triageEl.querySelectorAll("[data-bfilter]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.barangFilter = btn.dataset.bfilter;
        renderBarang();
      });
    });

    const query = state.barangQuery.trim().toLowerCase();
    const filtered = state.products.filter((p) => {
      if (state.barangFilter === "ARCHIVED") {
        if (!p.archived) return false;
      } else {
        if (p.archived) return false;
        if (state.barangFilter === "EMPTY" && p.stockQty !== 0) return false;
        if (state.barangFilter === "LOW" && !(p.stockQty > 0 && p.stockQty <= p.minStock)) return false;
        if (state.barangFilter === "EXPIRING" && !isExpiringSoon(p.expiredDate)) return false;
      }
      if (query) {
        const hay = `${p.name} ${p.category} ${p.barcode}`.toLowerCase();
        return hay.includes(query);
      }
      return true;
    });

    // Tautan filter arsip bila ada produk arsip atau sedang membuka tab Arsip
    const archiveToggleHtml = (archivedProds.length > 0 || state.barangFilter === "ARCHIVED") ? `
      <div class="archive-bar" style="grid-column:1 / -1;">
        <span class="muted-note">${state.barangFilter === "ARCHIVED" ? "Menampilkan produk yang diarsipkan (soft-delete)." : `${archivedProds.length} produk diarsipkan`}</span>
        <button type="button" class="btn-link-muted ${state.barangFilter === "ARCHIVED" ? "is-active" : ""}" id="btnToggleArchived">
          ${state.barangFilter === "ARCHIVED" ? "← Kembali ke aktif" : `Lihat arsip (${archivedProds.length})`}
        </button>
      </div>
    ` : "";

    if (filtered.length === 0) {
      listEl.innerHTML = archiveToggleHtml + `
        <div class="state-panel">
          <h3 class="state-title">Tidak ada barang di filter ini</h3>
          <p class="state-desc">Ubah filter triase atau kata pencarian untuk melihat barang lainnya.</p>
          <button type="button" class="btn-outline btn-compact" id="btnResetBarangFilter">Tampilkan semua aktif</button>
        </div>
      `;
      const rst = listEl.querySelector("#btnResetBarangFilter");
      if (rst) {
        rst.addEventListener("click", () => {
          state.barangFilter = "ALL";
          state.barangQuery = "";
          $("barangSearchInput").value = "";
          renderBarang();
        });
      }
    } else {
      listEl.innerHTML = archiveToggleHtml + filtered.map((p) => {
        const expanded = state.expandedProductId === p.id;
        const margin = p.sellPrice - p.costPrice;
        const pct = Math.min(100, Math.round((p.stockQty / Math.max(1, p.minStock * 3)) * 100));
        const fillCls = p.stockQty === 0 ? "is-red" : p.stockQty <= p.minStock ? "is-amber" : "";
        const statusBadge = p.archived
          ? `<span class="stamp-tag is-muted">Arsip</span>`
          : p.stockQty === 0
            ? `<span class="stamp-tag is-red">Habis</span>`
            : p.stockQty <= p.minStock
              ? `<span class="stamp-tag is-amber">Tipis</span>`
              : isExpiringSoon(p.expiredDate)
                ? `<span class="stamp-tag is-amber">Segera exp</span>`
                : `<span class="stamp-tag is-green">Aman</span>`;

        const drawerHtml = expanded ? `
          <div class="inv-drawer">
            <div class="kv-list">
              <div class="kv-row"><span>Harga modal / jual</span><strong class="tnum">${rp(p.costPrice)} / ${rp(p.sellPrice)}</strong></div>
              <div class="kv-row"><span>Barcode</span><strong class="mono">${esc(p.barcode || "-")}</strong></div>
              <div class="kv-row"><span>Satuan</span><strong>${p.units.map((u) => `${esc(u.name)}${u.conv > 1 ? ` (${u.conv}) ${rp(u.price)}` : ""}`).join(", ")}</strong></div>
              ${p.expiredDate ? `<div class="kv-row"><span>Kedaluwarsa</span><strong class="tnum">${esc(p.expiredDate)}</strong></div>` : ""}
            </div>
            <div class="inv-drawer-actions">
              ${!p.archived ? `<button type="button" class="btn-tonal-indigo btn-sm" data-inv-act="restock" data-pid="${esc(p.id)}">Stok masuk</button>` : ""}
              ${!p.archived ? `<button type="button" class="btn-outline btn-sm" data-inv-act="retur" data-pid="${esc(p.id)}">Retur barang</button>` : ""}
              <button type="button" class="btn-outline btn-sm" data-inv-act="edit" data-pid="${esc(p.id)}">Edit barang</button>
              <button type="button" class="${p.archived ? "btn-tonal-indigo" : "btn-danger-soft"} btn-sm" data-inv-act="archive" data-pid="${esc(p.id)}">${p.archived ? "Pulihkan" : "Arsipkan"}</button>
            </div>
          </div>
        ` : "";

        return `
          <article class="inv-row-card ${expanded ? "is-expanded" : ""}">
            <div class="inv-row-summary">
              <div class="inv-row-head">
                <button type="button" class="inv-expand-trigger" data-expand-pid="${esc(p.id)}" aria-expanded="${expanded}">
                  <span class="inv-name">${esc(p.name)}</span>
                  <span class="inv-sub tnum">${esc(p.category)} · Jual ${rp(p.sellPrice)} · Laba +${rp(margin)}</span>
                </button>
                ${statusBadge}
              </div>
              <div class="inv-quick-bar">
                <div class="inv-gauge-col">
                  <div class="row-between">
                    <span class="muted-note tnum">Stok <strong>${p.stockQty} ${esc(p.baseUnit)}</strong> (min. ${p.minStock})</span>
                    <span class="muted-note">${expanded ? "Tutup ▲" : "Detail ▼"}</span>
                  </div>
                  <div class="progress-track" aria-hidden="true">
                    <div class="progress-fill ${fillCls}" style="width:${Math.max(4, pct)}%;"></div>
                  </div>
                </div>
                ${p.archived
                  ? `<button type="button" class="btn-tonal-indigo btn-sm" data-inv-act="archive" data-pid="${esc(p.id)}">Pulihkan</button>`
                  : `<button type="button" class="btn-tonal-indigo btn-sm" data-inv-act="restock" data-pid="${esc(p.id)}">+ Stok</button>`
                }
              </div>
            </div>
            ${drawerHtml}
          </article>
        `;
      }).join("");
    }

    const toggleArch = listEl.querySelector("#btnToggleArchived");
    if (toggleArch) {
      toggleArch.addEventListener("click", () => {
        state.barangFilter = state.barangFilter === "ARCHIVED" ? "ALL" : "ARCHIVED";
        renderBarang();
      });
    }

    listEl.querySelectorAll("[data-expand-pid]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const pid = btn.dataset.expandPid;
        state.expandedProductId = state.expandedProductId === pid ? null : pid;
        renderBarang();
      });
    });

    listEl.querySelectorAll("[data-inv-act]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const pid = btn.dataset.pid;
        const act = btn.dataset.invAct;
        const prod = getProduct(pid);
        if (!prod) return;
        if (act === "restock") openStockMovementModal(prod, "IN");
        if (act === "retur") openStockMovementModal(prod, "RETUR");
        if (act === "edit") openProductFormModal(prod);
        if (act === "archive") {
          prod.archived = !prod.archived;
          state.auditLogs.unshift({
            at: nowShortDate(),
            action: prod.archived ? "ARCHIVE" : "RESTORE",
            role: state.currentRole,
            delta: 0,
            product: prod.name,
            note: prod.archived ? "Produk diarsipkan (soft-delete)" : "Produk dipulihkan ke katalog aktif"
          });
          showToast(prod.archived ? `${prod.name} dipindahkan ke arsip.` : `${prod.name} dipulihkan.`);
          renderShell();
        }
      });
    });
  }

  function openStockMovementModal(prod, initialMode = "IN") {
    let mode = initialMode;
    let qty = 10;
    let reason = "Barang rusak";
    const wholesaleUnit = prod.units.find((u) => u.conv > 1);

    openModal(`Mutasi stok: ${prod.name}`, (body) => {
      const renderForm = () => {
        const effectiveDelta = mode === "IN" ? qty : -Math.min(qty, prod.stockQty);
        const afterQty = Math.max(0, prod.stockQty + effectiveDelta);
        const presets = [5, 10, 20];
        body.innerHTML = `
          <div class="segmented-bar" role="tablist" aria-label="Pilih jenis mutasi stok">
            <button type="button" class="seg-btn ${mode === "IN" ? "is-active" : ""}" data-smode="IN">Stok masuk (+)</button>
            <button type="button" class="seg-btn ${mode === "RETUR" ? "is-active" : ""}" data-smode="RETUR">Retur barang (−)</button>
          </div>

          <div class="ledger-card stack-sm">
            <div class="kv-row"><span>Stok saat ini</span><strong class="tnum">${prod.stockQty} ${esc(prod.baseUnit)}</strong></div>
            <div class="kv-row"><span>Setelah disimpan</span><strong class="tnum" style="color:var(--indigo-stamp);">${afterQty} ${esc(prod.baseUnit)}</strong></div>
          </div>

          <div class="field-row">
            <label class="field-label" for="stockQtyInput">Jumlah (${esc(prod.baseUnit)})</label>
            <input id="stockQtyInput" class="field-input tnum" type="number" min="1" value="${qty}">
          </div>

          <div class="chip-row" role="group" aria-label="Pilihan cepat jumlah stok">
            ${presets.map((n) => `<button type="button" class="ledger-chip tnum ${qty === n ? "is-selected" : ""}" data-sqty="${n}">+${n} ${esc(prod.baseUnit)}</button>`).join("")}
            ${wholesaleUnit ? `<button type="button" class="ledger-chip tnum ${qty === wholesaleUnit.conv ? "is-selected" : ""}" data-sqty="${wholesaleUnit.conv}">+1 ${esc(wholesaleUnit.name)} (${wholesaleUnit.conv})</button>` : ""}
          </div>

          ${mode === "RETUR" ? `
            <div class="field-row">
              <span class="field-label">Alasan retur</span>
              <div class="chip-row">
                ${["Barang rusak", "Kedaluwarsa", "Retur ke supplier"].map((r) => `
                  <button type="button" class="ledger-chip ${reason === r ? "is-selected" : ""}" data-sreason="${esc(r)}">${esc(r)}</button>
                `).join("")}
              </div>
            </div>
          ` : `
            <div class="field-row">
              <label class="field-label" for="stockNoteInput">Catatan supplier (opsional)</label>
              <input id="stockNoteInput" class="field-input" type="text" placeholder="Contoh: Kiriman agen pagi">
            </div>
          `}

          <div id="stockMoveErr" class="inline-alert is-danger" hidden role="alert"></div>
          <button type="button" class="btn-amber-cta btn-block" id="btnSaveStockMove">${mode === "IN" ? "Simpan stok masuk" : "Catat retur barang"}</button>
        `;

        body.querySelectorAll("[data-smode]").forEach((btn) => {
          btn.addEventListener("click", () => {
            mode = btn.dataset.smode;
            if (mode === "RETUR" && qty > prod.stockQty) qty = Math.max(1, prod.stockQty);
            renderForm();
          });
        });

        body.querySelectorAll("[data-sqty]").forEach((btn) => {
          btn.addEventListener("click", () => {
            qty = Number(btn.dataset.sqty);
            renderForm();
          });
        });

        body.querySelectorAll("[data-sreason]").forEach((btn) => {
          btn.addEventListener("click", () => {
            reason = btn.dataset.sreason;
            renderForm();
          });
        });

        const qtyIn = body.querySelector("#stockQtyInput");
        qtyIn.addEventListener("input", () => {
          qty = Math.max(0, Math.round(Number(qtyIn.value) || 0));
        });

        body.querySelector("#btnSaveStockMove").addEventListener("click", () => {
          const errEl = body.querySelector("#stockMoveErr");
          const val = Math.round(Number(qtyIn.value) || 0);
          if (val <= 0) {
            errEl.textContent = "Jumlah harus lebih dari 0.";
            errEl.hidden = false;
            return;
          }
          if (mode === "RETUR" && val > prod.stockQty) {
            errEl.textContent = `Jumlah retur melebihi stok tersedia (${prod.stockQty} ${prod.baseUnit}).`;
            errEl.hidden = false;
            return;
          }
          const delta = mode === "IN" ? val : -val;
          prod.stockQty += delta;
          const noteInput = body.querySelector("#stockNoteInput");
          const note = mode === "IN"
            ? (noteInput && noteInput.value.trim() ? noteInput.value.trim() : `Stok masuk ${val} ${prod.baseUnit}`)
            : reason;

          state.auditLogs.unshift({
            at: nowShortDate(),
            action: mode === "IN" ? "RESTOCK" : "RETUR",
            role: state.currentRole,
            delta,
            product: prod.name,
            note
          });
          logDiag("STOCK", `${mode === "IN" ? "Restock" : "Retur"} ${prod.name}: ${delta > 0 ? "+" : ""}${delta}`);
          closeModal();
          renderShell();
          showToast(mode === "IN" ? `Stok ${prod.name} ditambah +${val}.` : `Retur ${val} ${prod.baseUnit} dicatat.`);
        });
      };
      renderForm();
    }, "stock");
  }

  function openKulakanModal() {
    const lowItems = state.products
      .filter((p) => !p.archived && p.stockQty <= p.minStock)
      .map((p) => ({
        prod: p,
        buyQty: Math.max(p.minStock * 2 - p.stockQty, p.minStock)
      }));

    openModal("Daftar kulakan & pesan WA supplier", (body) => {
      if (lowItems.length === 0) {
        body.innerHTML = `
          <div class="state-panel">
            <h3 class="state-title">Semua stok aman</h3>
            <p class="state-desc">Tidak ada produk yang berada di bawah batas stok minimum saat ini.</p>
          </div>
        `;
        return;
      }

      const renderKulakan = () => {
        const estCost = lowItems.reduce((s, it) => s + it.buyQty * it.prod.costPrice, 0);
        body.innerHTML = `
          <div class="dark-summary-card">
            <span class="dark-summary-label">Estimasi modal kulakan (${lowItems.length} barang)</span>
            <strong class="dark-summary-value tnum">${rp(estCost)}</strong>
          </div>
          <div class="stack-sm">
            ${lowItems.map((it, idx) => `
              <div class="ledger-card row-between">
                <div style="min-width:0;flex:1;">
                  <strong style="display:block;font-size:13px;">${esc(it.prod.name)}</strong>
                  <span class="muted-note tnum">Stok ${it.prod.stockQty} · Modal ${rp(it.prod.costPrice)}/${esc(it.prod.baseUnit)}</span>
                </div>
                <div style="width:92px;">
                  <label class="sr-only" for="kulQty_${idx}">Jumlah beli ${esc(it.prod.name)}</label>
                  <input id="kulQty_${idx}" class="field-input tnum" type="number" min="0" value="${it.buyQty}" data-kul-idx="${idx}">
                </div>
              </div>
            `).join("")}
          </div>
          <div class="field-grid-2">
            <button type="button" class="btn-tonal-indigo" id="btnCopyWaKulakan">Salin WA supplier</button>
            <button type="button" class="btn-amber-cta" id="btnApplyAllRestock">Catat stok masuk</button>
          </div>
        `;

        body.querySelectorAll("[data-kul-idx]").forEach((inp) => {
          inp.addEventListener("change", () => {
            lowItems[Number(inp.dataset.kulIdx)].buyQty = Math.max(0, Math.round(Number(inp.value) || 0));
            renderKulakan();
          });
        });

        body.querySelector("#btnCopyWaKulakan").addEventListener("click", () => {
          const lines = [
            `Pesanan kulakan ${state.store.name}:`,
            ...lowItems.filter((it) => it.buyQty > 0).map((it) => `- ${it.prod.name}: ${it.buyQty} ${it.prod.baseUnit}`),
            `Estimasi total modal: ${rp(estCost)}`
          ];
          copyText(lines.join("\n"), "Daftar pesanan kulakan disalin untuk WA.");
        });

        body.querySelector("#btnApplyAllRestock").addEventListener("click", () => {
          let count = 0;
          for (const it of lowItems) {
            if (it.buyQty > 0) {
              it.prod.stockQty += it.buyQty;
              state.auditLogs.unshift({
                at: nowShortDate(),
                action: "RESTOCK",
                role: state.currentRole,
                delta: it.buyQty,
                product: it.prod.name,
                note: "Restock massal dari Daftar Kulakan"
              });
              count++;
            }
          }
          closeModal();
          renderShell();
          showToast(`${count} produk berhasil dicatat stok masuk.`);
        });
      };
      renderKulakan();
    }, "kulakan");
  }

  function openImportModal() {
    openModal("Import barang massal CSV", (body) => {
      body.innerHTML = `
        <div class="stack-md">
          <p class="muted-note">Gunakan format kolom: <code class="mono">nama,kategori,barcode,satuan,harga_modal,harga_jual,stok,min_stok</code>.</p>
          <button type="button" class="btn-outline btn-block" id="btnDownloadCsvTpl">Unduh template CSV</button>
          <div class="field-row">
            <label class="field-label" for="csvFileInput">Pilih berkas CSV dari perangkat</label>
            <input id="csvFileInput" class="field-input" type="file" accept=".csv,text/csv">
          </div>
          <button type="button" class="btn-amber-cta btn-block" id="btnSimImportCsv">Simulasikan impor 2 barang contoh</button>
        </div>
      `;

      body.querySelector("#btnDownloadCsvTpl").addEventListener("click", () => {
        const csv = [
          "nama,kategori,barcode,satuan,harga_modal,harga_jual,stok,min_stok",
          "Kopi Kapal Api 165g,Minuman,8991002109901,Bungkus,13500,16000,20,5",
          "Kecap Manis Botol 275ml,Sembako,8999999004422,Botol,12000,15000,12,4"
        ].join("\n");
        downloadFile("template-barang-kasa.csv", csv, "text/csv;charset=utf-8");
        showToast("Template CSV diunduh.");
      });

      body.querySelector("#btnSimImportCsv").addEventListener("click", () => {
        const idA = "p" + Date.now() + "a";
        const idB = "p" + Date.now() + "b";
        state.products.push(
          {
            id: idA, name: "Kopi Sachet Bubuk 165g (Impor)", barcode: "8991002109901", category: "Minuman",
            baseUnit: "Bungkus", costPrice: 13500, sellPrice: 16000, stockQty: 20, minStock: 5,
            expiredDate: "", archived: false,
            units: [{ id: idA + "u", name: "Bungkus", conv: 1, price: 16000 }]
          },
          {
            id: idB, name: "Kecap Manis 275ml (Impor)", barcode: "8999999004422", category: "Sembako",
            baseUnit: "Botol", costPrice: 12000, sellPrice: 15000, stockQty: 12, minStock: 4,
            expiredDate: "", archived: false,
            units: [{ id: idB + "u", name: "Botol", conv: 1, price: 15000 }]
          }
        );
        state.auditLogs.unshift({
          at: nowShortDate(),
          action: "IMPORT_CSV",
          role: state.currentRole,
          delta: 32,
          product: "2 produk CSV",
          note: "Impor massal simulasi CSV"
        });
        closeModal();
        renderShell();
        showToast("2 produk contoh berhasil diimpor.");
      });
    }, "import");
  }

  function openProductFormModal(editProd = null) {
    const isEdit = Boolean(editProd);
    const wholesale = editProd && editProd.units.find((u) => u.conv > 1);
    openModal(isEdit ? `Edit barang: ${editProd.name}` : "Tambah barang baru", (body) => {
      body.innerHTML = `
        <form id="productForm" class="stack-md" novalidate>
          <div class="ledger-card stack-sm">
            <h4 class="card-section-title">1. Informasi dasar</h4>
            <div class="field-row">
              <label class="field-label" for="pfName">Nama barang</label>
              <input id="pfName" class="field-input" type="text" value="${esc(editProd ? editProd.name : "")}" required>
            </div>
            <div class="field-grid-2">
              <div class="field-row">
                <label class="field-label" for="pfCategory">Kategori</label>
                <input id="pfCategory" class="field-input" type="text" value="${esc(editProd ? editProd.category : "Sembako")}">
              </div>
              <div class="field-row">
                <label class="field-label" for="pfUnit">Satuan dasar</label>
                <input id="pfUnit" class="field-input" type="text" value="${esc(editProd ? editProd.baseUnit : "Pcs")}">
              </div>
            </div>
            <div class="field-row">
              <label class="field-label" for="pfBarcode">Barcode (opsional)</label>
              <input id="pfBarcode" class="field-input mono" type="text" value="${esc(editProd ? editProd.barcode : "")}" placeholder="899...">
            </div>
          </div>

          <div class="ledger-card stack-sm">
            <h4 class="card-section-title">2. Harga &amp; stok</h4>
            <div class="field-grid-2">
              <div class="field-row">
                <label class="field-label" for="pfCost">Harga modal (Rp)</label>
                <input id="pfCost" class="field-input tnum" type="number" min="0" value="${editProd ? editProd.costPrice : 10000}">
              </div>
              <div class="field-row">
                <label class="field-label" for="pfSell">Harga jual (Rp)</label>
                <input id="pfSell" class="field-input tnum" type="number" min="0" value="${editProd ? editProd.sellPrice : 12000}">
              </div>
            </div>
            <div class="field-grid-2">
              <div class="field-row">
                <label class="field-label" for="pfStock">Stok (${esc(editProd ? editProd.baseUnit : "dasar")})</label>
                <input id="pfStock" class="field-input tnum" type="number" min="0" value="${editProd ? editProd.stockQty : 10}">
              </div>
              <div class="field-row">
                <label class="field-label" for="pfMin">Stok minimum</label>
                <input id="pfMin" class="field-input tnum" type="number" min="0" value="${editProd ? editProd.minStock : state.store.minStockDefault}">
              </div>
            </div>
            <div class="field-row">
              <label class="field-label" for="pfExp">Tanggal kedaluwarsa (opsional)</label>
              <input id="pfExp" class="field-input" type="date" value="${esc(editProd ? editProd.expiredDate : "")}">
            </div>
          </div>

          <div class="ledger-card stack-sm">
            <h4 class="card-section-title">3. Satuan grosir (opsional)</h4>
            <div class="field-grid-2">
              <div class="field-row">
                <label class="field-label" for="pfWName">Nama satuan grosir</label>
                <input id="pfWName" class="field-input" type="text" value="${esc(wholesale ? wholesale.name : "")}" placeholder="Contoh: Dus">
              </div>
              <div class="field-row">
                <label class="field-label" for="pfWConv">Isi per satuan grosir</label>
                <input id="pfWConv" class="field-input tnum" type="number" min="2" value="${wholesale ? wholesale.conv : ""}" placeholder="12">
              </div>
            </div>
            <div class="field-row">
              <label class="field-label" for="pfWPrice">Harga jual grosir (Rp)</label>
              <input id="pfWPrice" class="field-input tnum" type="number" min="0" value="${wholesale ? wholesale.price : ""}" placeholder="0">
            </div>
          </div>

          <div id="pfErr" class="inline-alert is-danger" hidden role="alert"></div>
          <button type="submit" class="btn-amber-cta btn-block">${isEdit ? "Simpan perubahan" : "Tambahkan barang"}</button>
        </form>
      `;

      body.querySelector("#productForm").addEventListener("submit", (ev) => {
        ev.preventDefault();
        const name = body.querySelector("#pfName").value.trim();
        const category = body.querySelector("#pfCategory").value.trim() || "Umum";
        const baseUnit = body.querySelector("#pfUnit").value.trim() || "Pcs";
        const barcode = body.querySelector("#pfBarcode").value.trim();
        const costPrice = Math.max(0, Math.round(Number(body.querySelector("#pfCost").value) || 0));
        const sellPrice = Math.max(0, Math.round(Number(body.querySelector("#pfSell").value) || 0));
        const stockQty = Math.max(0, Math.round(Number(body.querySelector("#pfStock").value) || 0));
        const minStock = Math.max(0, Math.round(Number(body.querySelector("#pfMin").value) || 0));
        const expiredDate = body.querySelector("#pfExp").value.trim();
        const wName = body.querySelector("#pfWName").value.trim();
        const wConv = Math.round(Number(body.querySelector("#pfWConv").value) || 0);
        const wPrice = Math.round(Number(body.querySelector("#pfWPrice").value) || 0);
        const errEl = body.querySelector("#pfErr");

        if (name.length < 2) {
          errEl.textContent = "Nama barang wajib diisi minimal 2 karakter.";
          errEl.hidden = false;
          return;
        }
        if (sellPrice <= 0) {
          errEl.textContent = "Harga jual harus lebih dari Rp0.";
          errEl.hidden = false;
          return;
        }

        const pid = isEdit ? editProd.id : "p" + Date.now();
        const units = [{ id: pid + "u1", name: baseUnit, conv: 1, price: sellPrice }];
        if (wName && wConv >= 2 && wPrice > 0) {
          units.push({ id: pid + "u2", name: wName, conv: wConv, price: wPrice });
        }

        if (isEdit) {
          const priceChanged = editProd.sellPrice !== sellPrice || editProd.costPrice !== costPrice;
          Object.assign(editProd, { name, category, baseUnit, barcode, costPrice, sellPrice, stockQty, minStock, expiredDate, units });
          if (priceChanged) {
            state.auditLogs.unshift({
              at: nowShortDate(),
              action: "PRICE_UPDATE",
              role: state.currentRole,
              delta: 0,
              product: name,
              note: `Harga diperbarui: modal ${rp(costPrice)}, jual ${rp(sellPrice)}`
            });
          }
        } else {
          state.products.unshift({ id: pid, name, category, baseUnit, barcode, costPrice, sellPrice, stockQty, minStock, expiredDate, archived: false, units });
          state.auditLogs.unshift({
            at: nowShortDate(),
            action: "PRODUCT_ADD",
            role: state.currentRole,
            delta: stockQty,
            product: name,
            note: `Barang baru ditambahkan (${rp(sellPrice)}/${baseUnit})`
          });
        }
        closeModal();
        renderShell();
        showToast(isEdit ? "Perubahan barang disimpan." : `${name} ditambahkan ke buku stok.`);
      });
    }, "productForm");
  }

  // =========================================================================
  // TAB 3: RIWAYAT & KASBON (MASTER-DETAIL)
  // =========================================================================
  function renderTransaksi() {
    const isMaster = state.currentRole === "MASTER";
    const rolePill = $("trxRolePill");
    rolePill.textContent = isMaster ? "Master" : "Baca-saja (Kasir)";
    rolePill.className = `stamp-tag ${isMaster ? "is-indigo" : "is-amber"}`;

    $("btnModeHistory").classList.toggle("is-active", state.trxMode === "HISTORY");
    $("btnModeHistory").setAttribute("aria-selected", String(state.trxMode === "HISTORY"));
    $("btnModeKasbon").classList.toggle("is-active", state.trxMode === "KASBON");
    $("btnModeKasbon").setAttribute("aria-selected", String(state.trxMode === "KASBON"));

    const pulseEl = $("trxPulseStrip");
    const filterRow = $("trxFilterRow");
    const listEl = $("transaksiListContainer");
    const detailHost = $("trxDetailHost");

    if (state.stateMode !== "ready") {
      pulseEl.innerHTML = "";
      filterRow.innerHTML = "";
      renderStatePanel(listEl, state.stateMode, state.trxMode === "HISTORY" ? "riwayat transaksi" : "catatan kasbon");
      detailHost.innerHTML = "";
      return;
    }

    if (state.trxMode === "HISTORY") {
      const filters = [
        { key: "TODAY", label: "Hari ini" },
        { key: "WEEK", label: "7 hari" },
        { key: "ALL", label: "Semua" },
        { key: "VOID", label: "Void" },
        { key: "RETUR", label: "Retur" }
      ];
      if (!filters.some((f) => f.key === state.trxFilter)) state.trxFilter = "TODAY";

      filterRow.innerHTML = filters.map((f) => `
        <button type="button" class="ledger-chip ${state.trxFilter === f.key ? "is-selected" : ""}" data-tfilter="${f.key}">${f.label}</button>
      `).join("");
      filterRow.querySelectorAll("[data-tfilter]").forEach((btn) => {
        btn.addEventListener("click", () => {
          state.trxFilter = btn.dataset.tfilter;
          state.voidConfirmTrxId = null;
          renderTransaksi();
        });
      });

      if (state.trxFilter === "RETUR") {
        const returs = state.auditLogs.filter((a) => a.action === "RETUR");
        pulseEl.innerHTML = `
          <div class="pulse-item"><span>Catatan retur barang</span><strong class="tnum">${returs.length} kejadian</strong></div>
          <span class="stamp-pill-dark">Audit BR-02</span>
        `;
        if (returs.length === 0) {
          listEl.innerHTML = `<div class="state-panel"><h3 class="state-title">Belum ada retur</h3><p class="state-desc">Retur barang dari tab Buku Stok akan tercatat di sini.</p></div>`;
        } else {
          listEl.innerHTML = returs.map((r) => `
            <div class="ledger-card stack-sm">
              <div class="row-between">
                <strong>${esc(r.product)}</strong>
                <span class="stamp-tag is-red tnum">${r.delta}</span>
              </div>
              <span class="muted-note">${esc(r.at)} · ${esc(r.role)} · ${esc(r.note)}</span>
            </div>
          `).join("");
        }
        detailHost.innerHTML = `<div class="state-panel"><h3 class="state-title">Catatan retur barang</h3><p class="state-desc">Retur dicatat sebagai log audit permanen dan mengurangi stok tanpa menghapus riwayat penjualan.</p></div>`;
        return;
      }

      const list = state.transactions.filter((t) => {
        if (state.trxFilter === "TODAY") return t.bucket === "TODAY";
        if (state.trxFilter === "WEEK") return t.bucket === "TODAY" || t.bucket === "WEEK";
        if (state.trxFilter === "VOID") return t.status === "VOID";
        return true;
      });

      const okList = list.filter((t) => t.status === "COMPLETED");
      const voidCount = list.filter((t) => t.status === "VOID").length;
      const omzet = okList.reduce((s, t) => s + t.total, 0);

      pulseEl.innerHTML = `
        <div class="pulse-item"><span>Omzet (${filters.find((f) => f.key === state.trxFilter).label})</span><strong class="tnum">${rp(omzet)}</strong></div>
        <div class="pulse-item"><span>Nota / Void</span><strong class="tnum">${okList.length} / ${voidCount}</strong></div>
        ${isMaster ? '<button type="button" class="btn-dark-pill" id="btnJumpProfitFromTrx">Laba/Rugi →</button>' : ""}
      `;
      const jumpBtn = pulseEl.querySelector("#btnJumpProfitFromTrx");
      if (jumpBtn) {
        jumpBtn.addEventListener("click", () => {
          state.activeTab = "profil";
          state.activeOwnerPanel = "profitLoss";
          state.profilPhoneSubpage = true;
          renderShell();
        });
      }

      if (list.length === 0) {
        listEl.innerHTML = `<div class="state-panel"><h3 class="state-title">Belum ada transaksi</h3><p class="state-desc">Tidak ada nota pada filter yang dipilih.</p></div>`;
        detailHost.innerHTML = `<div class="state-panel"><h3 class="state-title">Pilih transaksi</h3><p class="state-desc">Detail nota akan muncul di panel ini.</p></div>`;
        return;
      }

      if (!list.some((t) => t.id === state.selectedTrxId)) {
        state.selectedTrxId = list[0].id;
      }

      listEl.innerHTML = list.map((t) => {
        const isSel = t.id === state.selectedTrxId && isSplitViewport();
        const isVoid = t.status === "VOID";
        return `
          <button type="button" class="trx-card ${isSel ? "is-selected" : ""}" data-trx-id="${esc(t.id)}">
            <div class="trx-row-between">
              <span class="trx-invoice">${esc(t.invoiceNo)}</span>
              <span class="trx-total tnum ${isVoid ? "is-void" : ""}">${rp(t.total)}</span>
            </div>
            <div class="trx-row-between">
              <span class="muted-note">${esc(t.dateLabel)} · ${esc(t.cashierName)}</span>
              <div class="row-wrap">
                <span class="stamp-tag is-muted">${esc(t.method)}</span>
                <span class="stamp-tag ${isVoid ? "is-red" : "is-green"}">${isVoid ? "Void" : "Selesai"}</span>
              </div>
            </div>
          </button>
        `;
      }).join("");

      listEl.querySelectorAll("[data-trx-id]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const trx = state.transactions.find((t) => t.id === btn.dataset.trxId);
          if (!trx) return;
          state.selectedTrxId = trx.id;
          state.voidConfirmTrxId = null;
          if (isSplitViewport()) {
            renderTransaksi();
          } else {
            openModal(`Detail ${trx.invoiceNo}`, (body) => renderTrxDetail(body, trx, true), "trxDetail");
          }
        });
      });

      const activeTrx = list.find((t) => t.id === state.selectedTrxId) || list[0];
      renderTrxDetail(detailHost, activeTrx, false);
    } else {
      // MODE KASBON
      const filters = [
        { key: "UNPAID", label: "Belum lunas" },
        { key: "PAID", label: "Lunas" },
        { key: "ALL", label: "Semua" }
      ];
      if (!filters.some((f) => f.key === state.trxFilter)) state.trxFilter = "UNPAID";

      filterRow.innerHTML = filters.map((f) => `
        <button type="button" class="ledger-chip ${state.trxFilter === f.key ? "is-selected" : ""}" data-kfilter="${f.key}">${f.label}</button>
      `).join("");
      filterRow.querySelectorAll("[data-kfilter]").forEach((btn) => {
        btn.addEventListener("click", () => {
          state.trxFilter = btn.dataset.kfilter;
          renderTransaksi();
        });
      });

      const activeUnpaid = state.kasbons.filter((k) => k.status === "BELUM_LUNAS");
      const totalUnpaid = activeUnpaid.reduce((s, k) => s + Math.max(0, k.totalDebt - k.paidDebt), 0);

      pulseEl.innerHTML = `
        <div class="pulse-item"><span>Total piutang belum lunas</span><strong class="tnum">${rp(totalUnpaid)}</strong></div>
        <div class="pulse-item"><span>Pelanggan aktif</span><strong class="tnum">${activeUnpaid.length}</strong></div>
      `;

      const list = state.kasbons.filter((k) => {
        if (state.trxFilter === "UNPAID") return k.status === "BELUM_LUNAS";
        if (state.trxFilter === "PAID") return k.status === "LUNAS";
        return true;
      });

      if (list.length === 0) {
        listEl.innerHTML = `<div class="state-panel"><h3 class="state-title">Tidak ada catatan kasbon</h3><p class="state-desc">Transaksi dengan metode Kasbon di Meja Kasir akan tercatat otomatis di buku ini.</p></div>`;
        detailHost.innerHTML = `<div class="state-panel"><h3 class="state-title">Kartu kasbon</h3><p class="state-desc">Pilih pelanggan kasbon untuk melihat cicilan atau mencatat pembayaran.</p></div>`;
        return;
      }

      if (!list.some((k) => k.id === state.selectedKasbonId)) {
        state.selectedKasbonId = list[0].id;
      }

      listEl.innerHTML = list.map((k) => {
        const rem = Math.max(0, k.totalDebt - k.paidDebt);
        const pct = Math.min(100, Math.round((k.paidDebt / Math.max(1, k.totalDebt)) * 100));
        const isSel = k.id === state.selectedKasbonId && isSplitViewport();
        return `
          <button type="button" class="trx-card ${isSel ? "is-selected" : ""}" data-kb-id="${esc(k.id)}">
            <div class="trx-row-between">
              <strong style="font-size:14px;">${esc(k.customerName)}</strong>
              <span class="stamp-tag ${k.status === "LUNAS" ? "is-green" : "is-amber"}">${k.status === "LUNAS" ? "Lunas" : "Sisa " + rp(rem)}</span>
            </div>
            <div class="trx-row-between">
              <span class="muted-note mono">${esc(k.invoiceNo)}</span>
              <span class="muted-note tnum">${rp(k.paidDebt)} / ${rp(k.totalDebt)}</span>
            </div>
            <div class="progress-track" aria-hidden="true"><div class="progress-fill ${k.status === "LUNAS" ? "" : "is-amber"}" style="width:${pct}%;"></div></div>
          </button>
        `;
      }).join("");

      listEl.querySelectorAll("[data-kb-id]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const kb = state.kasbons.find((k) => k.id === btn.dataset.kbId);
          if (!kb) return;
          state.selectedKasbonId = kb.id;
          if (isSplitViewport()) {
            renderTransaksi();
          } else {
            openModal(`Kasbon: ${kb.customerName}`, (body) => renderKasbonDetail(body, kb, true), "kasbonDetail");
          }
        });
      });

      const activeKb = list.find((k) => k.id === state.selectedKasbonId) || list[0];
      renderKasbonDetail(detailHost, activeKb, false);
    }
  }

  function renderTrxDetail(host, trx, inModal) {
    if (!host || !trx) return;
    const isMaster = state.currentRole === "MASTER";
    const isVoid = trx.status === "VOID";
    const showVoidForm = state.voidConfirmTrxId === trx.id;

    host.innerHTML = `
      <div class="ledger-card stack-sm">
        <div class="row-between">
          <strong class="mono">${esc(trx.invoiceNo)}</strong>
          <span class="stamp-tag ${isVoid ? "is-red" : "is-green"}">${isVoid ? "Void" : "Selesai"}</span>
        </div>
        <div class="kv-list">
          <div class="kv-row"><span>Waktu</span><strong>${esc(trx.dateLabel)}</strong></div>
          <div class="kv-row"><span>Kasir</span><strong>${esc(trx.cashierName)}</strong></div>
          <div class="kv-row"><span>Pembayaran</span><strong>${esc(trx.method)}${trx.customerName ? ` (${esc(trx.customerName)})` : ""}</strong></div>
        </div>
        <hr class="divider-dashed">
        <div class="kv-list">
          ${trx.items.map((it) => `
            <div class="kv-row">
              <span>${esc(it.name)} (${it.qty} ${esc(it.unit)})</span>
              <strong class="tnum">${rp(it.subtotal)}</strong>
            </div>
          `).join("")}
        </div>
        <hr class="divider-dashed">
        <div class="kv-list">
          ${trx.discount > 0 ? `<div class="kv-row"><span>Diskon</span><strong class="tnum">-${rp(trx.discount)}</strong></div>` : ""}
          <div class="kv-row"><span>Total nota</span><strong class="tnum" style="color:var(--indigo-stamp);font-size:16px;">${rp(trx.total)}</strong></div>
        </div>
      </div>

      ${isVoid ? `
        <div class="inline-alert is-danger">
          Transaksi telah dibatalkan (Void) oleh ${esc(trx.voidBy)}. Alasan: "${esc(trx.voidReason)}". Stok telah dikembalikan (VOID_RESTORE).
        </div>
      ` : ""}

      <div class="field-grid-2">
        <button type="button" class="btn-indigo-primary" data-reprint-trx>Cetak ulang struk</button>
        <button type="button" class="btn-tonal-indigo" data-copy-trx-wa>Salin nota WA</button>
      </div>

      ${!isVoid && isMaster && !showVoidForm ? `
        <button type="button" class="btn-danger-soft btn-block" data-open-void>Batalkan transaksi (Void)</button>
      ` : ""}

      ${!isVoid && isMaster && showVoidForm ? `
        <div class="inline-confirm-box">
          <h4>Konfirmasi Void (tanpa hard-delete)</h4>
          <p class="muted-note">Stok barang akan dikembalikan otomatis ke gudang (VOID_RESTORE) dan catatan nota tetap tersimpan dengan cap Void.</p>
          <div class="field-row">
            <label class="field-label" for="voidReasonInput">Alasan pembatalan (min. 5 karakter)</label>
            <input id="voidReasonInput" class="field-input" type="text" placeholder="Contoh: Salah input jumlah belanja">
          </div>
          <div id="voidErr" class="inline-alert is-danger" hidden role="alert"></div>
          <div class="field-grid-2">
            <button type="button" class="btn-outline" data-cancel-void>Batal</button>
            <button type="button" class="btn-danger-soft" data-confirm-void>Konfirmasi Void</button>
          </div>
        </div>
      ` : ""}

      ${!isVoid && !isMaster ? `
        <div class="inline-alert is-warning">
          Mode baca-saja (Kasir): hanya akun Master yang dapat melakukan pembatalan transaksi (Void).
        </div>
      ` : ""}
    `;

    host.querySelector("[data-reprint-trx]").addEventListener("click", () => openReceiptModal(trx));
    host.querySelector("[data-copy-trx-wa]").addEventListener("click", () => {
      copyText(buildReceiptText(trx), "Nota disalin untuk WhatsApp.");
    });

    const openVoidBtn = host.querySelector("[data-open-void]");
    if (openVoidBtn) {
      openVoidBtn.addEventListener("click", () => {
        state.voidConfirmTrxId = trx.id;
        renderTrxDetail(host, trx, inModal);
      });
    }

    const cancelVoidBtn = host.querySelector("[data-cancel-void]");
    if (cancelVoidBtn) {
      cancelVoidBtn.addEventListener("click", () => {
        state.voidConfirmTrxId = null;
        renderTrxDetail(host, trx, inModal);
      });
    }

    const confirmVoidBtn = host.querySelector("[data-confirm-void]");
    if (confirmVoidBtn) {
      confirmVoidBtn.addEventListener("click", () => {
        const reason = host.querySelector("#voidReasonInput").value.trim();
        const errEl = host.querySelector("#voidErr");
        if (reason.length < 5) {
          errEl.textContent = "Alasan Void wajib diisi minimal 5 karakter.";
          errEl.hidden = false;
          return;
        }
        trx.status = "VOID";
        trx.voidReason = reason;
        trx.voidBy = activeUser().name;

        // Kembalikan stok dalam satuan dasar (VOID_RESTORE)
        let restoredTotal = 0;
        for (const it of trx.items) {
          const prod = getProduct(it.productId);
          if (prod) {
            const qtyBase = it.qty * (it.conv || 1);
            prod.stockQty += qtyBase;
            restoredTotal += qtyBase;
          }
        }

        // Tandai kasbon terkait bila ada
        const linkedKb = state.kasbons.find((k) => k.trxId === trx.id);
        if (linkedKb) {
          linkedKb.status = "LUNAS";
          linkedKb.paidDebt = linkedKb.totalDebt;
          linkedKb.payments.push({ at: nowShortDate(), amount: 0, method: "VOID", by: activeUser().name, note: "Nota dibatalkan (Void)" });
        }

        state.auditLogs.unshift({
          at: nowShortDate(),
          action: "VOID_RESTORE",
          role: "MASTER",
          delta: restoredTotal,
          product: trx.invoiceNo,
          note: `Void oleh ${activeUser().name}: ${reason}`
        });
        logDiag("VOID", `Void ${trx.invoiceNo} berhasil, stok dikembalikan +${restoredTotal}`);
        state.voidConfirmTrxId = null;

        if (inModal) closeModal();
        renderShell();
        showToast(`Nota ${trx.invoiceNo} dibatalkan (Void). Stok dikembalikan.`);
      });
    }
  }

  function renderKasbonDetail(host, kb, inModal) {
    if (!host || !kb) return;
    const remaining = Math.max(0, kb.totalDebt - kb.paidDebt);
    const pct = Math.min(100, Math.round((kb.paidDebt / Math.max(1, kb.totalDebt)) * 100));
    const chips = [20000, 50000].filter((n) => n < remaining);

    host.innerHTML = `
      <div class="dark-summary-card">
        <span class="dark-summary-label">${esc(kb.customerName)} · ${esc(kb.phone)}</span>
        <strong class="dark-summary-value tnum">${remaining > 0 ? rp(remaining) : "Lunas"}</strong>
        <span class="dark-summary-sub tnum">Terbayar ${rp(kb.paidDebt)} dari ${rp(kb.totalDebt)} (${pct}%) · ${esc(kb.invoiceNo)}</span>
      </div>

      ${remaining > 0 ? `
        <div class="ledger-card stack-sm">
          <h4 class="card-section-title">Catat cicilan / pelunasan</h4>
          <div class="chip-row" role="group" aria-label="Nominal cicilan cepat">
            ${chips.map((n) => `<button type="button" class="ledger-chip tnum" data-kb-chip="${n}">${rp(n)}</button>`).join("")}
            <button type="button" class="ledger-chip is-selected tnum" data-kb-chip="${remaining}">Lunasi sisa (${rp(remaining)})</button>
          </div>
          <div class="field-row">
            <label class="field-label" for="${inModal ? "mKbAmt" : "pKbAmt"}">Nominal bayar (Rp)</label>
            <input id="${inModal ? "mKbAmt" : "pKbAmt"}" class="field-input tnum" type="number" min="1" max="${remaining}" value="${remaining}">
          </div>
          <div class="chip-row" role="radiogroup" aria-label="Metode bayar cicilan">
            ${["TUNAI", "TRANSFER", "QRIS"].map((m) => `
              <button type="button" class="ledger-chip ${state.kasbonPayMethod === m ? "is-selected" : ""}" data-kb-method="${m}">${m === "TUNAI" ? "Tunai" : m === "TRANSFER" ? "Transfer" : "QRIS"}</button>
            `).join("")}
          </div>
          <div class="field-row">
            <label class="field-label" for="${inModal ? "mKbNote" : "pKbNote"}">Catatan (opsional)</label>
            <input id="${inModal ? "mKbNote" : "pKbNote"}" class="field-input" type="text" placeholder="Contoh: Cicilan ke-2">
          </div>
          <div id="kbPayErr" class="inline-alert is-danger" hidden role="alert"></div>
          <button type="button" class="btn-amber-cta btn-block" data-save-kb-pay>Simpan pembayaran kasbon</button>
        </div>
      ` : `<div class="inline-alert is-success">Seluruh kasbon atas nama ${esc(kb.customerName)} telah lunas.</div>`}

      <div class="ledger-card stack-sm">
        <div class="row-between">
          <h4 class="card-section-title" style="margin:0;">Riwayat pembayaran</h4>
          <button type="button" class="btn-tonal-indigo btn-sm" data-copy-kb-wa>Salin bukti WA</button>
        </div>
        ${kb.payments.length === 0
          ? `<p class="muted-note">Belum ada cicilan yang dicatat.</p>`
          : kb.payments.map((p) => `
              <div class="audit-row" style="padding:8px 0;">
                <div class="row-between">
                  <strong class="tnum">${p.amount > 0 ? rp(p.amount) : "Void"}</strong>
                  <span class="stamp-tag is-muted">${esc(p.method)}</span>
                </div>
                <span class="muted-note">${esc(p.at)} · ${esc(p.by)}${p.note ? ` · ${esc(p.note)}` : ""}</span>
              </div>
            `).join("")
        }
      </div>
    `;

    const amtInput = host.querySelector(inModal ? "#mKbAmt" : "#pKbAmt");
    host.querySelectorAll("[data-kb-chip]").forEach((btn) => {
      btn.addEventListener("click", () => {
        if (amtInput) amtInput.value = btn.dataset.kbChip;
      });
    });

    host.querySelectorAll("[data-kb-method]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.kasbonPayMethod = btn.dataset.kbMethod;
        renderKasbonDetail(host, kb, inModal);
      });
    });

    const saveBtn = host.querySelector("[data-save-kb-pay]");
    if (saveBtn && amtInput) {
      saveBtn.addEventListener("click", () => {
        const val = Math.round(Number(amtInput.value) || 0);
        const errEl = host.querySelector("#kbPayErr");
        if (val <= 0 || val > remaining) {
          errEl.textContent = `Nominal harus antara Rp1 dan ${rp(remaining)}.`;
          errEl.hidden = false;
          return;
        }
        const noteEl = host.querySelector(inModal ? "#mKbNote" : "#pKbNote");
        kb.paidDebt += val;
        if (kb.paidDebt >= kb.totalDebt) {
          kb.paidDebt = kb.totalDebt;
          kb.status = "LUNAS";
        }
        kb.payments.unshift({
          at: nowShortDate(),
          amount: val,
          method: state.kasbonPayMethod,
          by: activeUser().name,
          note: (noteEl && noteEl.value.trim()) || "Pembayaran cicilan"
        });
        logDiag("KASBON", `Cicilan ${kb.customerName} ${rp(val)} (${state.kasbonPayMethod})`);
        if (inModal) closeModal();
        renderShell();
        showToast(kb.status === "LUNAS" ? `Kasbon ${kb.customerName} lunas.` : `Cicilan ${rp(val)} disimpan.`);
      });
    }

    host.querySelector("[data-copy-kb-wa]").addEventListener("click", () => {
      const txt = [
        `Bukti Kasbon ${state.store.name}`,
        `Pelanggan: ${kb.customerName}`,
        `Nota: ${kb.invoiceNo}`,
        `Total utang: ${rp(kb.totalDebt)}`,
        `Sudah dibayar: ${rp(kb.paidDebt)}`,
        `Sisa utang: ${rp(remaining)}`
      ].join("\n");
      copyText(txt, "Bukti kasbon disalin untuk WhatsApp.");
    });
  }

  // =========================================================================
  // TAB 4: MEJA PEMILIK / PROFIL (MASTER-DETAIL)
  // =========================================================================
  function renderProfil() {
    const tab = $("tabProfil");
    tab.classList.toggle("is-phone-subpage", state.profilPhoneSubpage && !isSplitViewport());

    const u = activeUser();
    const pnl = calcMonthlyProfit(0);
    $("profilMonogram").textContent = initials(state.store.name);
    $("profilStoreName").textContent = state.store.name;
    $("profilStoreMeta").textContent = `${u.name} · ${state.store.plan === "PRO" ? "Plan Pro" : "Plan Free"} · Offline`;
    $("profilKpiProfit").textContent = rp(pnl.netProfit);
    $("profilKpiDebt").textContent = rp(pnl.uncollectedDebt);

    const cashiersCount = state.users.filter((x) => x.role === "KASIR").length;
    const errCount = state.diagLogs.filter((d) => d.isError).length;
    $("menuSubProfit").textContent = `Laba ${rp(pnl.netProfit)} · Piutang ${rp(pnl.uncollectedDebt)}`;
    $("menuSubCashiers").textContent = `${cashiersCount} akun kasir terdaftar`;
    $("menuSubReceipt").textContent = `Kertas ${state.store.paperSize}mm · Header, footer & live preview`;
    $("menuSubPrinter").textContent = state.store.savedPrinterName || "Belum ada printer tersimpan";
    $("menuSubDiag").textContent = errCount === 0 ? "Status sistem sehat · 0 error" : `${errCount} catatan error lokal`;

    document.querySelectorAll(".menu-row[data-owner-panel]").forEach((row) => {
      row.classList.toggle("is-active-row", row.dataset.ownerPanel === state.activeOwnerPanel);
    });

    $("profilDetailTitle").textContent = OWNER_PANEL_TITLES[state.activeOwnerPanel] || "Pengaturan";
    renderOwnerDetailPanel($("profilDetailHost"), state.activeOwnerPanel);
  }

  function renderOwnerDetailPanel(host, panel) {
    if (!host) return;
    if (state.stateMode !== "ready") {
      renderStatePanel(host, state.stateMode, OWNER_PANEL_TITLES[panel] || "panel pemilik");
      return;
    }

    if (panel === "profitLoss") {
      const p = calcMonthlyProfit(state.reportMonthOffset);
      const maxWeek = Math.max(1, ...p.weeks);
      host.innerHTML = `
        <div class="row-between">
          <strong style="font-size:14px;">${esc(p.label)}</strong>
          <div class="segmented-mini" role="group" aria-label="Pilih bulan laporan">
            <button type="button" class="seg-mini-btn ${state.reportMonthOffset === -1 ? "is-active" : ""}" data-rmonth="-1">Nov</button>
            <button type="button" class="seg-mini-btn ${state.reportMonthOffset === 0 ? "is-active" : ""}" data-rmonth="0">Des</button>
          </div>
        </div>

        <div class="dark-summary-card">
          <span class="dark-summary-label">Laba bersih akrual (Omzet − Diskon − HPP Snapshot)</span>
          <strong class="dark-summary-value tnum">${rp(p.netProfit)}</strong>
          <span class="dark-summary-sub tnum">${p.trxCount} transaksi selesai · Margin ${p.gross > 0 ? Math.round((p.netProfit / p.gross) * 100) : 0}%</span>
        </div>

        <div class="ledger-card kv-list">
          <div class="kv-row"><span>Omzet kotor</span><strong class="tnum">${rp(p.gross)}</strong></div>
          <div class="kv-row"><span>Total diskon</span><strong class="tnum">-${rp(p.discount)}</strong></div>
          <div class="kv-row"><span>HPP Snapshot (modal)</span><strong class="tnum">-${rp(p.hpp)}</strong></div>
          <hr class="divider-dashed">
          <div class="kv-row"><span><strong>Laba bersih akrual</strong></span><strong class="tnum" style="color:var(--green-stamp);">${rp(p.netProfit)}</strong></div>
        </div>

        <div class="inline-alert is-warning">
          <div class="row-between">
            <span>Piutang kasbon belum tertagih (terpisah dari laba)</span>
            <strong class="tnum">${rp(p.uncollectedDebt)}</strong>
          </div>
        </div>

        <div class="ledger-card">
          <h4 class="card-section-title">Omzet mingguan (simulasi)</h4>
          <div class="chart-bars" role="img" aria-label="Grafik batang omzet mingguan">
            ${p.weeks.map((val, i) => {
              const h = Math.max(8, Math.round((val / maxWeek) * 100));
              return `
                <div class="chart-col">
                  <span class="chart-val tnum">${val > 0 ? Math.round(val / 1000) + "rb" : "0"}</span>
                  <div class="chart-track"><div class="chart-bar" style="height:${h}%;"></div></div>
                  <span class="chart-lbl">M${i + 1}</span>
                </div>
              `;
            }).join("")}
          </div>
        </div>

        <div class="field-grid-2">
          <button type="button" class="btn-outline" id="btnExportPnlCsv">Ekspor CSV</button>
          <button type="button" class="btn-tonal-indigo" id="btnCopyPnlWa">Salin ringkasan WA</button>
        </div>
      `;

      host.querySelectorAll("[data-rmonth]").forEach((btn) => {
        btn.addEventListener("click", () => {
          state.reportMonthOffset = Number(btn.dataset.rmonth);
          renderOwnerDetailPanel(host, "profitLoss");
        });
      });

      host.querySelector("#btnExportPnlCsv").addEventListener("click", () => {
        const csv = `Periode,Omzet Kotor,Diskon,HPP Snapshot,Laba Bersih Akrual,Piutang Belum Tertagih\n"${p.label}",${p.gross},${p.discount},${p.hpp},${p.netProfit},${p.uncollectedDebt}\n`;
        downloadFile("laporan-laba-rugi-kasa.csv", csv, "text/csv;charset=utf-8");
        showToast("Laporan CSV diunduh.");
      });

      host.querySelector("#btnCopyPnlWa").addEventListener("click", () => {
        const msg = `Laporan ${state.store.name} (${p.label})\nOmzet: ${rp(p.gross)}\nDiskon: ${rp(p.discount)}\nHPP: ${rp(p.hpp)}\nLaba Bersih: ${rp(p.netProfit)}\nPiutang Kasbon: ${rp(p.uncollectedDebt)}`;
        copyText(msg, "Ringkasan laporan disalin untuk WA.");
      });
      return;
    }

    if (panel === "storePin") {
      host.innerHTML = `
        <form id="formStoreInfo" class="ledger-card stack-sm" novalidate>
          <h4 class="card-section-title">Identitas toko</h4>
          <div class="field-row">
            <label class="field-label" for="stName">Nama toko</label>
            <input id="stName" class="field-input" type="text" value="${esc(state.store.name)}">
          </div>
          <div class="field-row">
            <label class="field-label" for="stAddr">Alamat struk</label>
            <input id="stAddr" class="field-input" type="text" value="${esc(state.store.address)}">
          </div>
          <div class="field-grid-2">
            <div class="field-row">
              <label class="field-label" for="stPhone">Telepon / WA</label>
              <input id="stPhone" class="field-input" type="tel" value="${esc(state.store.phone)}">
            </div>
            <div class="field-row">
              <label class="field-label" for="stMinStock">Default stok min.</label>
              <input id="stMinStock" class="field-input tnum" type="number" min="1" value="${state.store.minStockDefault}">
            </div>
          </div>
          <button type="submit" class="btn-amber-cta btn-block">Simpan identitas toko</button>
        </form>

        <form id="formChangePin" class="ledger-card stack-sm" novalidate>
          <h4 class="card-section-title">Ubah PIN Master</h4>
          <div class="field-grid-2">
            <div class="field-row">
              <label class="field-label" for="oldMasterPin">PIN lama</label>
              <input id="oldMasterPin" class="field-input tnum" type="password" inputmode="numeric" maxlength="4" placeholder="4 digit">
            </div>
            <div class="field-row">
              <label class="field-label" for="newMasterPin">PIN baru (4 digit)</label>
              <input id="newMasterPin" class="field-input tnum" type="password" inputmode="numeric" maxlength="4" placeholder="4 digit">
            </div>
          </div>
          <div id="pinChangeErr" class="inline-alert is-danger" hidden role="alert"></div>
          <button type="submit" class="btn-indigo-primary btn-block">Perbarui PIN Master</button>
        </form>
      `;

      host.querySelector("#formStoreInfo").addEventListener("submit", (ev) => {
        ev.preventDefault();
        const nm = host.querySelector("#stName").value.trim();
        if (nm.length < 2) {
          showToast("Nama toko minimal 2 karakter.");
          return;
        }
        state.store.name = nm;
        state.store.header = nm.toUpperCase();
        state.store.address = host.querySelector("#stAddr").value.trim();
        state.store.phone = host.querySelector("#stPhone").value.trim();
        state.store.minStockDefault = Math.max(1, Math.round(Number(host.querySelector("#stMinStock").value) || 5));
        renderShell();
        showToast("Identitas toko diperbarui.");
      });

      host.querySelector("#formChangePin").addEventListener("submit", (ev) => {
        ev.preventDefault();
        const master = state.users.find((u) => u.role === "MASTER");
        const oldP = host.querySelector("#oldMasterPin").value.trim();
        const newP = host.querySelector("#newMasterPin").value.trim();
        const errEl = host.querySelector("#pinChangeErr");
        errEl.hidden = true;
        if (oldP !== master.pin) {
          errEl.textContent = "PIN lama tidak sesuai.";
          errEl.hidden = false;
          return;
        }
        if (!/^\d{4}$/.test(newP)) {
          errEl.textContent = "PIN baru wajib tepat 4 digit angka.";
          errEl.hidden = false;
          return;
        }
        master.pin = newP;
        host.querySelector("#oldMasterPin").value = "";
        host.querySelector("#newMasterPin").value = "";
        logDiag("AUTH", "PIN Master diperbarui");
        showToast("PIN Master berhasil diubah.");
      });
      return;
    }

    if (panel === "cashiers") {
      const cashiers = state.users.filter((u) => u.role === "KASIR");
      host.innerHTML = `
        <div class="stack-sm">
          ${cashiers.map((c) => {
            const isResetOpen = state.resetCashierId === c.id;
            return `
              <div class="ledger-card stack-sm">
                <div class="row-between">
                  <div>
                    <strong>${esc(c.name)}</strong>
                    <div class="muted-note">Kasir (3 tab baca-saja) · PIN: ${esc(c.pin)}</div>
                  </div>
                  <span class="stamp-tag ${c.active ? "is-green" : "is-muted"}">${c.active ? "Aktif" : "Nonaktif"}</span>
                </div>
                <div class="field-grid-2">
                  <button type="button" class="btn-outline btn-sm" data-toggle-cashier="${esc(c.id)}">${c.active ? "Nonaktifkan" : "Aktifkan"}</button>
                  <button type="button" class="btn-tonal-indigo btn-sm" data-open-creset="${esc(c.id)}">${isResetOpen ? "Tutup" : "Reset PIN"}</button>
                </div>
                ${isResetOpen ? `
                  <div class="inline-disc-editor">
                    <label class="sr-only" for="cResetPin_${esc(c.id)}">PIN baru 4 digit</label>
                    <input id="cResetPin_${esc(c.id)}" class="field-input tnum" type="password" inputmode="numeric" maxlength="4" placeholder="PIN baru 4 digit">
                    <button type="button" class="btn-indigo-primary btn-sm" data-save-creset="${esc(c.id)}">Simpan</button>
                  </div>
                ` : ""}
              </div>
            `;
          }).join("")}
        </div>

        <form id="formAddCashier" class="ledger-card stack-sm" novalidate>
          <h4 class="card-section-title">Tambah akun kasir baru</h4>
          <div class="field-grid-2">
            <div class="field-row">
              <label class="field-label" for="newCashierName">Nama kasir</label>
              <input id="newCashierName" class="field-input" type="text" placeholder="Contoh: Budi">
            </div>
            <div class="field-row">
              <label class="field-label" for="newCashierPin">PIN (4 digit)</label>
              <input id="newCashierPin" class="field-input tnum" type="password" inputmode="numeric" maxlength="4" placeholder="4 digit">
            </div>
          </div>
          <div id="addCashierErr" class="inline-alert is-danger" hidden role="alert"></div>
          <button type="submit" class="btn-amber-cta btn-block">+ Tambah kasir</button>
        </form>
      `;

      host.querySelectorAll("[data-toggle-cashier]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const u = state.users.find((x) => x.id === btn.dataset.toggleCashier);
          if (u) {
            u.active = !u.active;
            renderProfil();
            showToast(`${u.name} ${u.active ? "diaktifkan" : "dinonaktifkan"}.`);
          }
        });
      });

      host.querySelectorAll("[data-open-creset]").forEach((btn) => {
        btn.addEventListener("click", () => {
          state.resetCashierId = state.resetCashierId === btn.dataset.openCreset ? null : btn.dataset.openCreset;
          renderOwnerDetailPanel(host, "cashiers");
        });
      });

      host.querySelectorAll("[data-save-creset]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const uid = btn.dataset.saveCreset;
          const inp = host.querySelector(`#cResetPin_${escSel(uid)}`);
          const val = (inp && inp.value.trim()) || "";
          if (!/^\d{4}$/.test(val)) {
            showToast("PIN baru wajib 4 digit angka.");
            return;
          }
          const u = state.users.find((x) => x.id === uid);
          if (u) {
            u.pin = val;
            u.failed = 0;
            u.lockedUntil = 0;
            state.resetCashierId = null;
            renderOwnerDetailPanel(host, "cashiers");
            showToast(`PIN ${u.name} diperbarui.`);
          }
        });
      });

      host.querySelector("#formAddCashier").addEventListener("submit", (ev) => {
        ev.preventDefault();
        const nm = host.querySelector("#newCashierName").value.trim();
        const pn = host.querySelector("#newCashierPin").value.trim();
        const errEl = host.querySelector("#addCashierErr");
        errEl.hidden = true;
        if (nm.length < 2 || !/^\d{4}$/.test(pn)) {
          errEl.textContent = "Isi nama kasir minimal 2 karakter dan PIN 4 digit angka.";
          errEl.hidden = false;
          return;
        }
        state.users.push({ id: "u-" + Date.now(), name: nm, role: "KASIR", pin: pn, active: true, failed: 0, lockedUntil: 0 });
        renderProfil();
        showToast(`Akun kasir ${nm} ditambahkan.`);
      });
      return;
    }

    if (panel === "auditLogs") {
      const filters = ["ALL", "SALE", "RESTOCK", "RETUR", "VOID_RESTORE", "PRICE_UPDATE"];
      const list = state.auditLogs.filter((a) => state.auditFilter === "ALL" || a.action === state.auditFilter);
      host.innerHTML = `
        <div class="chip-scroll-row" role="group" aria-label="Filter jenis log audit">
          ${filters.map((f) => `<button type="button" class="ledger-chip ${state.auditFilter === f ? "is-selected" : ""}" data-afilter="${f}">${f === "ALL" ? "Semua" : f}</button>`).join("")}
        </div>
        <div class="ledger-card" style="padding:0;">
          ${list.length === 0
            ? `<div style="padding:16px;"><p class="muted-note">Belum ada log untuk filter ini.</p></div>`
            : list.map((a) => {
                const badgeCls = a.delta > 0 ? "is-green" : a.delta < 0 ? "is-red" : "is-indigo";
                return `
                  <div class="audit-row">
                    <div class="row-between">
                      <strong>${esc(a.product)}</strong>
                      <div class="row-wrap">
                        <span class="stamp-tag is-muted">${esc(a.action)}</span>
                        ${a.delta !== 0 ? `<span class="stamp-tag ${badgeCls} tnum">${a.delta > 0 ? "+" : ""}${a.delta}</span>` : ""}
                      </div>
                    </div>
                    <span class="muted-note">${esc(a.at)} · ${esc(a.role)} · ${esc(a.note)}</span>
                  </div>
                `;
              }).join("")
          }
        </div>
      `;
      host.querySelectorAll("[data-afilter]").forEach((btn) => {
        btn.addEventListener("click", () => {
          state.auditFilter = btn.dataset.afilter;
          renderOwnerDetailPanel(host, "auditLogs");
        });
      });
      return;
    }

    if (panel === "receiptTemplate") {
      const sampleTrx = state.transactions[0] || {
        invoiceNo: "NATA-D1-20261228-0001", dateLabel: nowShortDate(), cashierName: activeUser().name,
        method: "TUNAI", status: "COMPLETED", gross: 36000, discount: 0, total: 36000, paid: 50000, change: 14000,
        items: [{ name: "Minyak Goreng Kemasan 1L", unit: "Botol", qty: 2, unitPrice: 18000, subtotal: 36000 }]
      };
      host.innerHTML = `
        <div class="ledger-card stack-sm">
          <div class="row-between">
            <span class="field-label">Lebar kertas</span>
            <div class="segmented-mini" role="group" aria-label="Pilih lebar kertas thermal">
              <button type="button" class="seg-mini-btn ${state.store.paperSize === 58 ? "is-active" : ""}" data-tpl-size="58">58mm</button>
              <button type="button" class="seg-mini-btn ${state.store.paperSize === 80 ? "is-active" : ""}" data-tpl-size="80">80mm</button>
            </div>
          </div>
          <div class="field-row">
            <label class="field-label" for="tplHeader">Header struk</label>
            <input id="tplHeader" class="field-input" type="text" value="${esc(state.store.header)}">
          </div>
          <div class="field-row">
            <label class="field-label" for="tplFooter">Footer struk</label>
            <input id="tplFooter" class="field-input" type="text" value="${esc(state.store.footer)}">
          </div>
          <label class="check-row" for="tplLogoCheck">
            <input id="tplLogoCheck" type="checkbox" ${state.store.showLogo ? "checked" : ""}>
            <span>Tampilkan blok logo toko di bagian atas struk</span>
          </label>
        </div>

        <div id="liveReceiptPreviewWrap" class="receipt-wrap ${state.store.paperSize === 80 ? "is-80mm" : ""}">
          <div class="receipt-zigzag-top" aria-hidden="true"></div>
          <pre id="liveReceiptPre" class="receipt-paper">${esc(buildReceiptText(sampleTrx))}</pre>
          <div class="receipt-zigzag-bottom" aria-hidden="true"></div>
        </div>
      `;

      const refreshPreview = () => {
        const wrap = host.querySelector("#liveReceiptPreviewWrap");
        wrap.classList.toggle("is-80mm", state.store.paperSize === 80);
        host.querySelector("#liveReceiptPre").textContent = buildReceiptText(sampleTrx);
        $("menuSubReceipt").textContent = `Kertas ${state.store.paperSize}mm · Header, footer & live preview`;
      };

      host.querySelectorAll("[data-tpl-size]").forEach((btn) => {
        btn.addEventListener("click", () => {
          state.store.paperSize = Number(btn.dataset.tplSize);
          renderOwnerDetailPanel(host, "receiptTemplate");
        });
      });
      host.querySelector("#tplHeader").addEventListener("input", (ev) => { state.store.header = ev.target.value; refreshPreview(); });
      host.querySelector("#tplFooter").addEventListener("input", (ev) => { state.store.footer = ev.target.value; refreshPreview(); });
      host.querySelector("#tplLogoCheck").addEventListener("change", (ev) => { state.store.showLogo = ev.target.checked; refreshPreview(); });
      return;
    }

    if (panel === "bluetooth") {
      host.innerHTML = `
        <div class="ledger-card stack-sm">
          <h4 class="card-section-title">Printer thermal tersimpan</h4>
          <div class="kv-row"><span>Perangkat</span><strong>${esc(state.store.savedPrinterName)}</strong></div>
          <div class="kv-row"><span>Alamat MAC</span><strong class="mono">${esc(state.store.savedPrinterMac)}</strong></div>
          <button type="button" class="btn-amber-cta btn-block" id="btnTestPrintBt">Uji cetak thermal ESC/POS</button>
        </div>

        <div class="ledger-card stack-sm">
          <h4 class="card-section-title">Perangkat Bluetooth terpasang (simulasi)</h4>
          ${PRINTER_PRESETS.map((pr) => {
            const isActive = pr.mac === state.store.savedPrinterMac;
            return `
              <div class="row-between" style="padding:6px 0;border-bottom:1px solid var(--ink-rule);">
                <div>
                  <strong style="display:block;font-size:13px;">${esc(pr.name)}</strong>
                  <span class="muted-note mono">${esc(pr.mac)}</span>
                </div>
                <button type="button" class="${isActive ? "btn-indigo-primary" : "btn-outline"} btn-sm" data-pick-bt="${esc(pr.mac)}">${isActive ? "Terpilih" : "Pilih"}</button>
              </div>
            `;
          }).join("")}
        </div>

        <div class="ledger-card">
          <h4 class="card-section-title">Scanner Bluetooth HID</h4>
          <p class="muted-note">Scanner barcode eksternal mode keyboard HID langsung terbaca di kolom cari Meja Kasir dan tombol Enter menambah item otomatis.</p>
        </div>
      `;

      host.querySelectorAll("[data-pick-bt]").forEach((btn) => {
        btn.addEventListener("click", () => {
          const found = PRINTER_PRESETS.find((x) => x.mac === btn.dataset.pickBt);
          if (found) {
            state.store.savedPrinterName = found.name;
            state.store.savedPrinterMac = found.mac;
            renderProfil();
            showToast(`Printer ${found.name} dipilih.`);
          }
        });
      });

      host.querySelector("#btnTestPrintBt").addEventListener("click", () => {
        logDiag("PRINT", `Uji cetak ke ${state.store.savedPrinterName} (${state.store.savedPrinterMac})`);
        showToast(`Uji cetak berhasil dikirim ke ${state.store.savedPrinterName}.`);
      });
      return;
    }

    if (panel === "backupPlan") {
      host.innerHTML = `
        <div class="ledger-card stack-sm">
          <h4 class="card-section-title">Backup &amp; pulihkan lokal (DB v3)</h4>
          <p class="muted-note">Seluruh produk, transaksi, kasbon, dan log audit diekspor ke satu berkas JSON lokal tanpa cloud.</p>
          <div class="field-grid-2">
            <button type="button" class="btn-indigo-primary" id="btnExportJson">Unduh backup JSON</button>
            <button type="button" class="btn-outline" id="btnOpenRestoreInProfil">Pulihkan JSON</button>
          </div>
        </div>

        <div class="ledger-card stack-sm">
          <h4 class="card-section-title">Paket operasional</h4>
          <div class="plan-pick-grid" role="radiogroup" aria-label="Pilih paket operasional">
            <button type="button" class="plan-pick-card ${state.store.plan === "FREE" ? "is-selected" : ""}" data-prof-plan="FREE" aria-pressed="${state.store.plan === "FREE"}">
              <strong>Plan Free</strong>
              <span>Lokal 1 perangkat · backup manual</span>
            </button>
            <button type="button" class="plan-pick-card ${state.store.plan === "PRO" ? "is-selected" : ""}" data-prof-plan="PRO" aria-pressed="${state.store.plan === "PRO"}">
              <strong>Plan Pro</strong>
              <span>Multi-perangkat · outbox sinkronisasi</span>
            </button>
          </div>
        </div>

        <div class="inline-confirm-box">
          <h4>Zona bahaya: Reset toko</h4>
          <p class="muted-note">Menghapus seluruh data simulasi dan mengembalikan aplikasi ke Setup Wizard langkah 1.</p>
          ${!state.resetPinBoxOpen ? `
            <button type="button" class="btn-danger-soft btn-block" id="btnOpenResetConfirm">Reset seluruh data toko</button>
          ` : `
            <div class="field-row">
              <label class="field-label" for="resetConfirmPinInput">Masukkan PIN Master untuk konfirmasi</label>
              <input id="resetConfirmPinInput" class="field-input tnum" type="password" inputmode="numeric" maxlength="4" placeholder="4 digit PIN Master">
            </div>
            <div id="resetPinErr" class="inline-alert is-danger" hidden role="alert"></div>
            <div class="field-grid-2">
              <button type="button" class="btn-outline" id="btnCancelResetStore">Batal</button>
              <button type="button" class="btn-danger-soft" id="btnConfirmResetStore">Ya, reset toko</button>
            </div>
          `}
        </div>
      `;

      host.querySelector("#btnExportJson").addEventListener("click", () => {
        const payload = {
          schemaVersion: 3,
          exportedAt: new Date().toISOString(),
          store: state.store,
          products: state.products,
          transactions: state.transactions,
          kasbons: state.kasbons,
          auditLogs: state.auditLogs
        };
        downloadFile("backup-kasa-pos-v3.json", JSON.stringify(payload, null, 2), "application/json");
        logDiag("BACKUP", "Ekspor JSON DB v3 berhasil");
        showToast("Berkas backup-kasa-pos-v3.json diunduh.");
      });

      host.querySelector("#btnOpenRestoreInProfil").addEventListener("click", openSetupRestoreModal);

      host.querySelectorAll("[data-prof-plan]").forEach((btn) => {
        btn.addEventListener("click", () => {
          state.store.plan = btn.dataset.profPlan;
          renderProfil();
          showToast(`Paket diubah ke ${state.store.plan === "PRO" ? "Plan Pro" : "Plan Free"}.`);
        });
      });

      const openResetBtn = host.querySelector("#btnOpenResetConfirm");
      if (openResetBtn) {
        openResetBtn.addEventListener("click", () => {
          state.resetPinBoxOpen = true;
          renderOwnerDetailPanel(host, "backupPlan");
        });
      }

      const cancelResetBtn = host.querySelector("#btnCancelResetStore");
      if (cancelResetBtn) {
        cancelResetBtn.addEventListener("click", () => {
          state.resetPinBoxOpen = false;
          renderOwnerDetailPanel(host, "backupPlan");
        });
      }

      const confirmResetBtn = host.querySelector("#btnConfirmResetStore");
      if (confirmResetBtn) {
        confirmResetBtn.addEventListener("click", () => {
          const master = state.users.find((u) => u.role === "MASTER");
          const pin = host.querySelector("#resetConfirmPinInput").value.trim();
          const errEl = host.querySelector("#resetPinErr");
          if (pin !== master.pin) {
            errEl.textContent = "PIN Master salah. Reset dibatalkan.";
            errEl.hidden = false;
            return;
          }
          const vp = state.viewport;
          const sc = state.scale;
          state = createInitialState();
          state.viewport = vp;
          state.scale = sc;
          state.route = "setup";
          state.setupStep = 1;
          renderAll();
          showToast("Data toko direset. Mulai dari Setup Wizard.");
        });
      }
      return;
    }

    if (panel === "diagnostics") {
      const errCount = state.diagLogs.filter((d) => d.isError).length;
      host.innerHTML = `
        <div class="ledger-card kv-list">
          <div class="kv-row"><span>Basis data lokal</span><strong>SQLite v3 (WAL + FTS4)</strong></div>
          <div class="kv-row"><span>Status error</span><strong class="tnum" style="color:${errCount ? "var(--red-stamp)" : "var(--green-stamp)"};">${errCount} error</strong></div>
          <div class="kv-row"><span>Total catatan sesi</span><strong class="tnum">${state.diagLogs.length}</strong></div>
        </div>
        <div class="field-grid-2">
          <button type="button" class="btn-outline" id="btnExportDiag">Ekspor log (.txt)</button>
          <button type="button" class="btn-danger-soft" id="btnClearDiag">Bersihkan log</button>
        </div>
        <div class="ledger-card" style="padding:0;">
          ${state.diagLogs.map((d) => `
            <div class="audit-row">
              <div class="row-between">
                <span class="stamp-tag ${d.isError ? "is-red" : "is-muted"}">${esc(d.cat)}</span>
                <span class="muted-note mono">${esc(d.time)}</span>
              </div>
              <span style="font-size:12px;">${esc(d.msg)}</span>
            </div>
          `).join("")}
        </div>
      `;

      host.querySelector("#btnExportDiag").addEventListener("click", () => {
        const text = state.diagLogs.map((d) => `[${d.time}] [${d.cat}] ${d.msg}`).join("\n");
        downloadFile("diagnostik-kasa-pos.txt", text, "text/plain;charset=utf-8");
        showToast("Log diagnostik diunduh.");
      });

      host.querySelector("#btnClearDiag").addEventListener("click", () => {
        state.diagLogs = [{ time: nowTimeLabel(), cat: "UI", isError: false, msg: "Log diagnostik dibersihkan" }];
        renderProfil();
        showToast("Log diagnostik dibersihkan.");
      });
      return;
    }

    if (panel === "tour") {
      const idx = Math.max(0, Math.min(TOUR_STEPS.length - 1, state.tourStep));
      const [title, desc] = TOUR_STEPS[idx];
      host.innerHTML = `
        <div class="tour-progress-bar" aria-hidden="true">
          ${TOUR_STEPS.map((_, i) => `<span class="tour-dot ${i === idx ? "is-active" : i < idx ? "is-done" : ""}"></span>`).join("")}
        </div>
        <div class="ledger-card stack-sm">
          <span class="stamp-tag is-indigo tnum" style="align-self:flex-start;">Langkah ${idx + 1} dari ${TOUR_STEPS.length}</span>
          <h4 style="margin:0;font-size:16px;">${esc(title)}</h4>
          <p class="muted-note" style="font-size:13px;color:var(--ink-primary);">${esc(desc)}</p>
        </div>
        <div class="field-grid-2">
          <button type="button" class="btn-outline" id="btnTourPrev" ${idx === 0 ? "disabled" : ""}>← Sebelumnya</button>
          <button type="button" class="btn-amber-cta" id="btnTourNext">${idx === TOUR_STEPS.length - 1 ? "Selesai" : "Berikutnya →"}</button>
        </div>
      `;
      host.querySelector("#btnTourPrev").addEventListener("click", () => {
        if (state.tourStep > 0) {
          state.tourStep--;
          renderOwnerDetailPanel(host, "tour");
        }
      });
      host.querySelector("#btnTourNext").addEventListener("click", () => {
        if (state.tourStep < TOUR_STEPS.length - 1) {
          state.tourStep++;
          renderOwnerDetailPanel(host, "tour");
        } else {
          state.tourStep = 0;
          showToast("Tur 10 langkah selesai.");
          renderOwnerDetailPanel(host, "tour");
        }
      });
    }
  }

  // =========================================================================
  // Event Listeners Global (One-Time Wiring)
  // =========================================================================
  function initEvents() {
    // Stage toolbar
    document.querySelectorAll("[data-vp]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.viewport = btn.dataset.vp;
        renderAll();
      });
    });

    document.querySelectorAll("[data-role]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.currentRole = btn.dataset.role;
        if (state.currentRole === "KASIR" && state.activeTab === "profil") {
          state.activeTab = "kasir";
        }
        renderAll();
        showToast(`Peran aktif: ${state.currentRole === "MASTER" ? "Master (4 tab)" : "Kasir (3 tab)"}`);
      });
    });

    document.querySelectorAll("[data-route]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.route = btn.dataset.route;
        state.pinBuffer = "";
        state.loginRecoveryOpen = false;
        renderAll();
      });
    });

    $("selectStateMode").addEventListener("change", (ev) => {
      state.stateMode = ev.target.value;
      renderAll();
    });

    document.querySelectorAll("[data-scale]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.scale = btn.dataset.scale;
        applyStageClasses();
      });
    });

    // Setup Wizard
    ["setupStoreName", "setupOwnerName"].forEach((id) => {
      $(id).addEventListener("input", updateSetupLivePreview);
    });
    document.querySelectorAll(".plan-pick-card[data-setup-plan]").forEach((card) => {
      card.addEventListener("click", () => {
        state.setupPlan = card.dataset.setupPlan;
        renderSetup();
      });
    });
    $("btnSetupPrev").addEventListener("click", () => {
      if (state.setupStep > 1) {
        state.setupStep--;
        renderSetup();
      }
    });
    $("btnSetupNext").addEventListener("click", () => {
      if (validateSetupStep(state.setupStep) && state.setupStep < 3) {
        state.setupStep++;
        renderSetup();
      }
    });
    $("btnSetupRestoreTop").addEventListener("click", openSetupRestoreModal);
    $("formSetup").addEventListener("submit", (ev) => {
      ev.preventDefault();
      if (!validateSetupStep(3)) return;
      const storeName = $("setupStoreName").value.trim();
      const ownerName = $("setupOwnerName").value.trim();
      const masterPin = $("setupMasterPin").value.trim();
      const q = $("setupQuestion").value.trim();
      const a = $("setupAnswer").value.trim().toLowerCase();
      const cName = $("setupCashierName").value.trim();
      const cPin = $("setupCashierPin").value.trim();

      state.store.name = storeName;
      state.store.header = storeName.toUpperCase();
      state.store.plan = state.setupPlan;
      state.store.recoveryQuestion = q;
      state.store.recoveryAnswer = a;

      state.users = [{ id: "u-master", name: ownerName, role: "MASTER", pin: masterPin, active: true, failed: 0, lockedUntil: 0 }];
      if (cName && cPin) {
        state.users.push({ id: "u-kasir", name: cName, role: "KASIR", pin: cPin, active: true, failed: 0, lockedUntil: 0 });
      }
      state.selectedLoginUserId = "u-master";
      state.currentRole = "MASTER";
      state.route = "main";
      state.activeTab = "kasir";
      state.setupStep = 1;
      logDiag("SETUP", `Setup toko ${storeName} selesai (${state.setupPlan})`);
      renderAll();
      showToast(`Toko ${storeName} siap digunakan.`);
    });

    // Login PIN & Inline Recovery
    $("pinKeypad").querySelectorAll("[data-digit]").forEach((btn) => {
      btn.addEventListener("click", () => handlePinDigit(btn.dataset.digit));
    });
    $("btnPinClear").addEventListener("click", () => {
      state.pinBuffer = "";
      renderLogin();
    });
    $("btnPinBack").addEventListener("click", () => {
      state.pinBuffer = state.pinBuffer.slice(0, -1);
      renderLogin();
    });
    $("btnShowRecoveryInline").addEventListener("click", () => {
      state.loginRecoveryOpen = true;
      $("inlineRecErr").hidden = true;
      renderLogin();
    });
    $("btnBackToPin").addEventListener("click", () => {
      state.loginRecoveryOpen = false;
      renderLogin();
    });
    $("btnInlineRecSubmit").addEventListener("click", () => {
      const ans = $("inlineRecAnswer").value.trim().toLowerCase();
      const newPin = $("inlineRecNewPin").value.trim();
      const errEl = $("inlineRecErr");
      errEl.hidden = true;
      if (ans !== state.store.recoveryAnswer.toLowerCase()) {
        errEl.textContent = "Jawaban pemulihan tidak cocok (simulasi: Bandung).";
        errEl.hidden = false;
        return;
      }
      if (!/^\d{4}$/.test(newPin)) {
        errEl.textContent = "PIN Master baru wajib tepat 4 digit angka.";
        errEl.hidden = false;
        return;
      }
      const master = state.users.find((u) => u.role === "MASTER");
      if (master) {
        master.pin = newPin;
        master.failed = 0;
        master.lockedUntil = 0;
        state.selectedLoginUserId = master.id;
      }
      $("inlineRecAnswer").value = "";
      $("inlineRecNewPin").value = "";
      state.loginRecoveryOpen = false;
      state.pinBuffer = "";
      logDiag("AUTH", "PIN Master dipulihkan secara offline");
      renderLogin();
      showToast(`PIN Master berhasil diganti ke ${newPin}.`);
    });

    // Navigasi Tab Utama (Side Rail & Bottom Bar)
    document.querySelectorAll(".rail-item, .bottom-nav-item").forEach((btn) => {
      btn.addEventListener("click", () => {
        const target = btn.dataset.tab;
        if (target === "profil" && state.currentRole !== "MASTER") {
          showToast("Tab Profil hanya untuk akun Master.");
          return;
        }
        state.activeTab = target;
        state.profilPhoneSubpage = false;
        renderShell();
      });
    });

    // Logout / Ganti shift
    const doLogout = () => {
      state.route = "login";
      state.pinBuffer = "";
      state.loginRecoveryOpen = false;
      renderAll();
    };
    $("btnRailLogout").addEventListener("click", doLogout);
    $("btnTopLogout").addEventListener("click", doLogout);
    $("btnProfilLogout").addEventListener("click", doLogout);

    // Tab 1: Kasir
    $("btnTopResetCart").addEventListener("click", () => {
      state.cart = [];
      state.orderDiscount = 0;
      state.editingDiscKey = null;
      state.checkoutStage = "review";
      renderKasir();
      $("btnTopResetCart").hidden = true;
      showToast("Slip belanja dikosongkan.");
    });

    $("kasirSearchInput").addEventListener("input", (ev) => {
      state.kasirQuery = ev.target.value;
      renderKasir();
    });

    $("kasirSearchInput").addEventListener("keydown", (ev) => {
      if (ev.key === "Enter") {
        const code = state.kasirQuery.trim();
        const match = state.products.find((p) => !p.archived && p.barcode === code && p.stockQty > 0);
        if (match) {
          ev.preventDefault();
          if (addToCart(match, match.units[0])) {
            state.kasirQuery = "";
            $("kasirSearchInput").value = "";
            renderKasir();
            showToast(`Barcode cocok: +1 ${match.name}`);
          }
        }
      }
    });

    $("btnOpenScanner").addEventListener("click", openScannerModal);
    $("btnOpenSlipReview").addEventListener("click", () => openCheckoutModal("review"));
    $("btnOpenExpressPay").addEventListener("click", () => openCheckoutModal("pay"));

    // Tab 2: Buku Stok
    $("barangSearchInput").addEventListener("input", (ev) => {
      state.barangQuery = ev.target.value;
      renderBarang();
    });
    $("btnAddProduct").addEventListener("click", () => openProductFormModal(null));
    $("btnOpenKulakan").addEventListener("click", openKulakanModal);
    $("btnOpenImport").addEventListener("click", openImportModal);

    // Tab 3: Riwayat & Kasbon
    $("btnModeHistory").addEventListener("click", () => {
      state.trxMode = "HISTORY";
      state.trxFilter = "TODAY";
      renderTransaksi();
    });
    $("btnModeKasbon").addEventListener("click", () => {
      state.trxMode = "KASBON";
      state.trxFilter = "UNPAID";
      renderTransaksi();
    });

    // Tab 4: Meja Pemilik / Profil
    const openOwnerPanel = (key) => {
      state.activeOwnerPanel = key;
      state.profilPhoneSubpage = true;
      state.resetPinBoxOpen = false;
      state.resetCashierId = null;
      renderProfil();
    };
    $("btnProfilEditHero").addEventListener("click", () => openOwnerPanel("storePin"));
    document.querySelectorAll("[data-owner-panel]").forEach((btn) => {
      btn.addEventListener("click", () => openOwnerPanel(btn.dataset.ownerPanel));
    });
    $("btnProfilBack").addEventListener("click", () => {
      state.profilPhoneSubpage = false;
      renderProfil();
    });
    $("btnProfilScaleNormal").addEventListener("click", () => {
      state.scale = "normal";
      applyStageClasses();
    });
    $("btnProfilScaleLarge").addEventListener("click", () => {
      state.scale = "large";
      applyStageClasses();
    });

    // Modal close & Keyboard navigation
    $("btnCloseModal").addEventListener("click", closeModal);
    $("modalBackdrop").addEventListener("click", (ev) => {
      if (ev.target === $("modalBackdrop")) closeModal();
    });

    document.addEventListener("keydown", (ev) => {
      if (ev.key === "Escape" && !$("modalBackdrop").hidden) {
        closeModal();
        return;
      }
      if (state.route === "login" && !state.loginRecoveryOpen && $("modalBackdrop").hidden) {
        if (/^[0-9]$/.test(ev.key)) {
          handlePinDigit(ev.key);
        } else if (ev.key === "Backspace") {
          state.pinBuffer = state.pinBuffer.slice(0, -1);
          renderLogin();
        }
      }
    });

    window.addEventListener("resize", () => {
      if (state.route === "main" && (state.activeTab === "transaksi" || state.activeTab === "profil")) {
        renderShell();
      }
    });
  }

  initEvents();
  renderAll();
})();
