/*
 * 盤面のカメラ（Issue #67）。見た目だけを扱い、サーバーへは何も送らない。
 * - 初めは自分の駒（data-viewer）を中心に拡大して表示する。
 * - 右上の全体マップを押すと盤面全体を表示し、もう一度押すと自分の駒の位置に戻る。
 * - 盤面をドラッグすると表示する範囲を動かせる。自分の駒から離れると「自分の位置に戻る」ボタンを出す。
 * - 5秒ごとの自動更新をまたいでも同じ範囲を表示するよう、表示範囲をこのタブの sessionStorage に保存する。
 *   自分の手番になったら保存を消し、自分の駒の位置に戻る。
 * - 全体マップで同じマスに重なっている駒は、1秒ごとに一番上の駒を切り替えて、全員の番号が読めるようにする。
 */
(() => {
  const view = document.getElementById('board-view');
  const stage = document.getElementById('board-stage');
  if (!view || !stage) {
    return;
  }
  const minimap = document.getElementById('minimap');
  const miniView = document.getElementById('mini-view');
  const hint = document.getElementById('mm-hint');
  const meBtn = document.getElementById('me-btn');
  const turnBar = document.getElementById('turn-bar');

  const W = Number(view.dataset.boardWidth);
  const H = Number(view.dataset.boardHeight);
  const VIEWER = Number(view.dataset.viewer);
  const ZOOM = 0.85;          // 自分の駒の周りを表示するときの拡大率
  const EDGE = 30;            // 盤面の端に残す余白
  const DRAG_THRESHOLD = 5;   // これより短い移動はクリックとして扱う
  const storageKey = 'board-camera:' + (view.dataset.gameId || 'preview');

  let follow = VIEWER;        // カメラが追う駒
  let cam = null;             // ドラッグで動かした表示の中心（null なら follow の駒を追う）
  let overview = false;       // 盤面全体を表示しているか
  let zoom = ZOOM;
  let shown = { x: W / 2, y: H / 2 };   // いま画面の中心に見えている盤面上の位置

  function pieceCenter(playerNumber) {
    const square = stage.querySelector(`.piece[data-player="${playerNumber}"]`)?.closest('.square-node');
    return square ? [Number(square.dataset.x), Number(square.dataset.y)] : [W / 2, H / 2];
  }

  function save() {
    try {
      sessionStorage.setItem(storageKey, JSON.stringify({ follow, cam, overview }));
    } catch (e) {
      // 保存できないブラウザでは、自動更新のたびに自分の駒へ戻るだけ
    }
  }

  function restore() {
    try {
      if (view.dataset.canTakeTurn === 'true') {
        sessionStorage.removeItem(storageKey);
        return;
      }
      const saved = JSON.parse(sessionStorage.getItem(storageKey) || 'null');
      if (saved) {
        follow = Number(saved.follow) || VIEWER;
        cam = saved.cam && Number.isFinite(saved.cam.x) ? saved.cam : null;
        overview = Boolean(saved.overview);
      }
    } catch (e) {
      // 壊れた値は無視する
    }
  }

  function place() {
    const vw = view.clientWidth;
    const bar = turnBar ? turnBar.offsetHeight + 24 : 0;   // 手番バーに隠れない高さ
    const vh = Math.max(120, view.clientHeight - bar);
    let tx;
    let ty;
    if (overview) {
      zoom = Math.min(vw / (W + 40), vh / (H + 40));
      tx = (vw - W * zoom) / 2;
      ty = (vh - H * zoom) / 2 + 6;
    } else {
      zoom = ZOOM;
      const [cx, cy] = cam ? [cam.x, cam.y] : pieceCenter(follow);
      tx = Math.min(EDGE, Math.max(vw - (W + EDGE) * zoom, vw / 2 - cx * zoom));
      ty = Math.min(EDGE, Math.max(vh - (H + EDGE) * zoom, vh / 2 - cy * zoom));
      shown = { x: (vw / 2 - tx) / zoom, y: (vh / 2 - ty) / zoom };
      if (cam) {
        // 盤面の端で止めたときは、中心も止めた位置に合わせる
        cam = shown;
      }
    }
    stage.style.transform = `translate(${tx}px, ${ty}px) scale(${zoom})`;

    if (miniView) {
      miniView.setAttribute('x', -tx / zoom);
      miniView.setAttribute('y', -ty / zoom);
      miniView.setAttribute('width', vw / zoom);
      miniView.setAttribute('height', view.clientHeight / zoom);
      miniView.style.display = overview ? 'none' : '';
    }
    view.classList.toggle('is-overview', overview);
    if (hint) {
      hint.textContent = overview ? 'クリックで自分の位置に戻る' : 'クリックで全体表示';
    }
    if (meBtn) {
      meBtn.hidden = overview || (cam === null && follow === VIEWER);
      if (minimap) {
        meBtn.style.top = (minimap.offsetTop + minimap.offsetHeight + 8) + 'px';
      }
    }
    save();
  }

  function backToMe() {
    follow = VIEWER;
    cam = null;
    overview = false;
    place();
  }

  // 全体マップ: 押すたびに全体表示と自分の位置を切り替える
  if (minimap) {
    const toggle = () => {
      if (overview) {
        backToMe();
      } else {
        overview = true;
        place();
      }
    };
    minimap.addEventListener('click', toggle);
    minimap.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        toggle();
      }
    });
  }
  meBtn?.addEventListener('click', backToMe);

  // プレイヤー欄を押すと、その人の駒の位置を表示する
  document.querySelectorAll('.pcard[data-player]').forEach((card) => {
    const show = () => {
      follow = Number(card.dataset.player);
      cam = null;
      overview = false;
      place();
    };
    card.addEventListener('click', show);
    card.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        show();
      }
    });
  });

  // 盤面のドラッグ: 手番バー・全体マップ・ボタンやリンクの上では始めない
  let pan = null;
  let suppressClick = false;
  view.addEventListener('pointerdown', (e) => {
    if (overview || e.button !== 0 || e.target.closest('.turn-bar, .minimap, .me-btn, button, a, input, form')) {
      return;
    }
    // 端で止まっているときも、見えている位置からそのまま動かす
    pan = { id: e.pointerId, sx: e.clientX, sy: e.clientY, cx: shown.x, cy: shown.y, moving: false };
  });
  view.addEventListener('pointermove', (e) => {
    if (!pan || e.pointerId !== pan.id) {
      return;
    }
    const dx = e.clientX - pan.sx;
    const dy = e.clientY - pan.sy;
    if (!pan.moving) {
      if (Math.hypot(dx, dy) < DRAG_THRESHOLD) {
        return;
      }
      pan.moving = true;
      view.classList.add('is-panning');
      try {
        view.setPointerCapture(e.pointerId);   // 盤面の外へ出てもドラッグを続ける
      } catch (err) {
        // 取れない環境でもドラッグ自体は続ける
      }
    }
    cam = { x: pan.cx - dx / zoom, y: pan.cy - dy / zoom };
    place();
  });
  const endPan = (e) => {
    if (!pan || e.pointerId !== pan.id) {
      return;
    }
    suppressClick = pan.moving;
    pan = null;
    view.classList.remove('is-panning');
    setTimeout(() => { suppressClick = false; }, 0);
  };
  view.addEventListener('pointerup', endPan);
  view.addEventListener('pointercancel', endPan);
  // ドラッグを終えたときのクリックで、マスなどの操作が動かないようにする
  view.addEventListener('click', (e) => {
    if (suppressClick) {
      e.preventDefault();
      e.stopPropagation();
    }
  }, true);

  addEventListener('resize', place);

  // 全体マップで同じマスに重なっている駒は、1秒ごとに一番下の駒を一番上へ移して順に見せる。
  // 駒は動かさず、描く順番（SVG の要素の順）だけを入れ替える。最初は自分の駒が一番上（サーバーが最後に描く）。
  // 「視差効果を減らす」設定では切り替えず、自分の駒を上にしたままにする。
  const CYCLE_MS = 1000;
  const reduceMotion = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const stacks = new Map();
  document.querySelectorAll('#minimap .mm-player').forEach((piece) => {
    const key = piece.dataset.squareId;
    if (!stacks.has(key)) {
      stacks.set(key, []);
    }
    stacks.get(key).push(piece);
  });
  const crowded = [...stacks.values()].filter((pieces) => pieces.length > 1);
  if (crowded.length > 0 && !reduceMotion && miniView) {
    setInterval(() => {
      crowded.forEach((pieces) => {
        const bottom = pieces.shift();
        miniView.before(bottom);
        pieces.push(bottom);
      });
    }, CYCLE_MS);
  }

  // 最初の表示はアニメーションなしで置く
  restore();
  view.classList.add('no-anim');
  place();
  requestAnimationFrame(() => requestAnimationFrame(() => view.classList.remove('no-anim')));
})();
