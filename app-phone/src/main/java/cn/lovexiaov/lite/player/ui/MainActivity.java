package cn.lovexiaov.lite.player.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.ViewTreeObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import cn.lovexiaov.lite.player.R;
import cn.lovexiaov.lite.player.core.data.ArtworkLoader;
import cn.lovexiaov.lite.player.core.data.LyricsLoader;
import cn.lovexiaov.lite.player.core.data.MediaScanner;
import cn.lovexiaov.lite.player.core.data.Settings;
import cn.lovexiaov.lite.player.core.data.SongMetaStore;
import cn.lovexiaov.lite.player.core.manager.CarMediaKeys;
import cn.lovexiaov.lite.player.core.manager.CarMediaSession;
import cn.lovexiaov.lite.player.core.manager.MediaMountReceiver;
import cn.lovexiaov.lite.player.core.manager.PlaybackController;
import cn.lovexiaov.lite.player.core.model.Lyrics;
import cn.lovexiaov.lite.player.core.model.MediaItem;
import cn.lovexiaov.lite.player.core.model.SongMeta;
import cn.lovexiaov.lite.player.core.util.TimeFormatter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 单 Activity：浏览（音乐/视频）、音乐播放页、视频舞台与全屏、横屏分栏。
 *
 * <p>页面层级不是三套 Activity，而是同一棵视图树里的三层可见性：
 * 浏览层常驻，播放页覆盖其上，视频全屏则隐藏左栏与面板、让舞台铺满。
 * 旋转时 Activity 重建，但播放状态在进程级 {@link PlaybackController} 里，
 * Surface 只重新绑定，不重新 prepare。
 */
public class MainActivity extends Activity implements
        MediaScanner.ScanCallback,
        PlaybackController.Listener,
        SeekBar.OnSeekBarChangeListener,
        VideoControls.Listener {

    private static final int REQUEST_READ_STORAGE = 1001;
    private static final int REQUEST_ALL_FILES_ACCESS = 1002;

    /** 存储广播来得很密（系统按文件逐个发索引完成事件），合并到最后一笔之后再扫。 */
    private static final long MEDIA_CHANGE_DEBOUNCE_MS = 4000L;
    /** 扫描回调异常丢失时的兜底，避免界面永久停在「正在扫描…」。 */
    private static final long SCAN_TIMEOUT_MS = 15000L;

    private static final int PAGE_BROWSE = 0;
    private static final int PAGE_PLAYER = 1;

    private static final String STATE_PAGE = "state_page";
    private static final String STATE_KIND_VIDEO = "state_kind_video";
    private static final String STATE_FOLDER_MODE = "state_folder_mode";
    private static final String STATE_AUDIO_EXPANDED = "state_audio_expanded";
    private static final String STATE_VIDEO_EXPANDED = "state_video_expanded";
    private static final String STATE_FULLSCREEN = "state_fullscreen";
    private static final String STATE_LYRICS = "state_lyrics";
    /** 旋转/全屏切换会重建 Activity；记下位置，重建后强制 seek 回去，防止从头播放。 */
    private static final String STATE_POSITION = "state_position";

    private View root;
    private View browsePage;
    private View appBar;
    private View videoPane;
    private View miniBar;
    private View playerPage;
    private View playerPanelBody;
    private View playerVisual;

    private TextView appTitle;
    private TextView appMeta;
    private TextView emptyText;
    private TextView emptyAction;
    private TextView btnViewMode;
    private TextView folderPath;

    private ListView musicList;
    private ListView videoList;

    private ImageButton btnRescan;
    private ImageButton btnMore;
    private ImageButton miniPlay;
    private ImageButton miniNext;
    private ImageButton playerClose;
    private TextView playerHeaderLabel;
    private ImageButton btnPlay;
    private ImageButton btnPrev;
    private ImageButton btnNext;
    private ImageButton btnShuffle;
    private ImageButton btnRepeat;
    private ImageButton btnPlayerMore;

    /** 播放页「更多」菜单项 id：与长按/无障碍无关，只是 PopupMenu 的本地序号 */
    private static final int MENU_META = 3;

    private View miniCover;
    private View playerCover;
    private MotifDrawable miniMotif;
    private MotifDrawable playerMotif;
    private ArtworkDrawable miniArtwork;
    private ArtworkDrawable playerArtwork;

    private ArtworkLoader artworkLoader;
    private boolean artworkEnabled;
    private int miniArtPx;
    private int playerArtPx;

    private TextView miniTitle;
    private TextView miniTime;
    private TextView playerTitle;
    private TextView playerArtist;
    private TextView playerState;
    private TextView playerNext;
    private TextView playerPosition;
    private TextView playerDuration;
    private TextView lyricsEmptyText;
    private View lyricsEmpty;
    private TextView lyricsAccess;
    private LyricsView playerLyrics;

    private View miniProgress;
    private View miniRest;
    private SeekBar playerSeek;

    private TabsBar tabs;
    private VideoStageHost stageHost;

    private MediaScanner scanner;
    private MediaMountReceiver mediaMountReceiver;
    private long lastStorageToastMs;
    private PlaybackController controller;
    private CarMediaKeys carKeys;
    private CarMediaSession carSession;
    private boolean legacyMediaReceiver;
    private MediaAdapter audioAdapter;
    private VideoAdapter videoAdapter;
    private FolderAdapter audioFolderAdapter;
    private FolderAdapter videoFolderAdapter;
    private SongMetaStore metaStore;
    private LyricsLoader lyricsLoader;

    /** 当前曲目的解析结果；换歌时整体替换。 */
    private SongMeta currentMeta;
    private Lyrics currentLyrics;
    private String lyricsSource = "";
    private int lyricsStatus = LyricsLoader.STATUS_NONE;
    /** 播放页当前显示封面还是歌词。 */
    private boolean lyricsMode;
    /** 当前条目键（类型 + id），用来判断异步结果是不是已经过期。 */
    private String boundItemKey = "";

    private final List<MediaItem> audioItems = new ArrayList<MediaItem>();
    private final List<MediaItem> videoItems = new ArrayList<MediaItem>();
    private final List<MediaFolder> audioFolders = new ArrayList<MediaFolder>();
    private final List<MediaFolder> videoFolders = new ArrayList<MediaFolder>();
    private final Set<String> audioExpanded = new HashSet<String>();
    private final Set<String> videoExpanded = new HashSet<String>();

    private int page = PAGE_BROWSE;
    private boolean kindVideo;
    private boolean folderMode;
    private boolean fullscreen;
    /** 上一次计算分栏所用的根布局宽度与方向，避免每次布局都重设 LayoutParams。 */
    private int appliedSplitWidth = -1;
    private boolean appliedSplitLand;
    /** 尺寸档位（sw + dpi）缓存，配置变化时只重读一次尺寸资源。 */
    private int appliedMetricsKey = Integer.MIN_VALUE;
    private boolean seekDragging;
    private boolean scanning;
    private boolean scanned;
    private boolean permissionDenied;
    private boolean scanRequested;
    /** 最近一次扫描失败或超时；交给 updateEmptyState 统一呈现，避免文案被覆盖。 */
    private boolean scanFailed;

    private final Runnable deferredRescan = new Runnable() {
        @Override
        public void run() {
            if (hasStoragePermission()) startScan(true);
        }
    };

    private final Runnable scanTimeout = new Runnable() {
        @Override
        public void run() {
            if (!scanning) return;
            // 不清空已有列表：上一次成功扫描的数据仍然可信，只是这次的回调没回来。
            scanning = false;
            scanRequested = false;
            scanFailed = true;
            updateCounts();
            updateEmptyState();
        }
    };

    private long boundCurrentId = -1L;
    private boolean boundPlaying;
    private List<MediaItem> queuedList;
    /** 旋转/全屏重建后待恢复的播放位置（毫秒），-1 表示无需恢复。 */
    private int pendingSeekMs = -1;

    private float density;

    /**
     * 传输控制图标按状态复用。
     *
     * <p>一次状态通知里 updatePlayIcons 会被三处调用，原先每处都新建
     * 4~6 个 IconDrawable（每个含 Path + Paint）；播放/暂停翻转时才需要换图。
     */
    private IconDrawable iconPlayDark;
    private IconDrawable iconPauseDark;
    private IconDrawable iconPlayLight;
    private IconDrawable iconPauseLight;
    private IconDrawable iconPrevDark;
    private IconDrawable iconNextDark;
    private IconDrawable iconNextLight;
    private Boolean lastPlayIconsPlaying;

    /** 总时长文本只在数值变化时重设，避免每 500ms 触发一次 TextView 重绘。 */
    private int lastDurationTextMs = -1;

    /** 全局布局监听持有 Activity，必须显式移除；VideoStageHost 那个已自行对称清理。 */
    private final ViewTreeObserver.OnGlobalLayoutListener globalLayoutListener =
            new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    applySplit();
                    updatePlayerCoverSize(isLandscape());
                }
            };

    /** 车机大屏远距离观看的字体放大系数；改这一个数字即可整体调大/调小字号。 */
    private static final float CAR_FONT_SCALE = 1.3f;

    @Override
    protected void attachBaseContext(Context newBase) {
        // 车机 / 大屏（sw≥480dp，如帝豪GL 8寸 1280x720@240dpi）远距离观看，
        // 字体整体放大；手机端（sw<480dp）保持原样。
        // 用 Resources 全局更新，Dialog / PopupMenu 等也一起放大。
        if (newBase.getResources().getConfiguration().smallestScreenWidthDp >= 480) {
            Resources res = newBase.getResources();
            Configuration config = new Configuration(res.getConfiguration());
            config.fontScale = CAR_FONT_SCALE;
            res.updateConfiguration(config, res.getDisplayMetrics());
        }
        super.attachBaseContext(newBase);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        density = getResources().getDisplayMetrics().density;

        bindViews();
        scanner = MediaScanner.getInstance(this);
        controller = PlaybackController.getInstance(this);
        setupCarKeys();
        setupMediaMountReceiver();

        artworkLoader = ArtworkLoader.getInstance(this);
        artworkEnabled = Settings.isArtworkEnabled(this);
        metaStore = SongMetaStore.getInstance(this);
        lyricsLoader = LyricsLoader.getInstance(this);

        audioAdapter = new MediaAdapter(this);
        videoAdapter = new VideoAdapter(this);
        audioFolderAdapter = new FolderAdapter(this, false);
        videoFolderAdapter = new FolderAdapter(this, true);
        audioAdapter.setArtworkEnabled(artworkEnabled);
        videoAdapter.setArtworkEnabled(artworkEnabled);
        audioFolderAdapter.setListener(new FolderAdapter.Listener() {
            @Override
            public void onPlayFolder(MediaFolder folder) {
                playFolder(folder, false);
            }
        });
        videoFolderAdapter.setListener(new FolderAdapter.Listener() {
            @Override
            public void onPlayFolder(MediaFolder folder) {
                playFolder(folder, true);
            }
        });
        musicList.setAdapter(audioAdapter);
        videoList.setAdapter(videoAdapter);

        setupListeners();
        controller.setListener(this);
        // 舞台常驻根布局，位置与可见性交给 VideoStageHost；这里只把 Surface 交给它接管，
        // 保证 SurfaceView 在整个界面生命周期里不离开窗口（离开就会被销毁重来）。
        stageHost = new VideoStageHost(findViewById(R.id.root),
                (AspectFrameLayout) findViewById(R.id.videoStageHost),
                findViewById(R.id.stageSlotInline),
                findViewById(R.id.stageSlotPanel),
                controller, this);

        if (savedInstanceState != null) {
            page = savedInstanceState.getInt(STATE_PAGE, PAGE_BROWSE);
            kindVideo = savedInstanceState.getBoolean(STATE_KIND_VIDEO, false);
            folderMode = savedInstanceState.getBoolean(STATE_FOLDER_MODE, false);
            fullscreen = savedInstanceState.getBoolean(STATE_FULLSCREEN, false);
            lyricsMode = savedInstanceState.getBoolean(STATE_LYRICS, false);
            restoreExpanded(audioExpanded, savedInstanceState.getStringArray(STATE_AUDIO_EXPANDED));
            restoreExpanded(videoExpanded, savedInstanceState.getStringArray(STATE_VIDEO_EXPANDED));
            // 重建后播放器可能已 seek 到 0（部分设备 setSurface 会重置进度），
            // 这里暂存位置，等 Surface 重新绑定后在 onResume 里恢复。
            pendingSeekMs = savedInstanceState.getInt(STATE_POSITION, -1);
        }

        tabs.selectSilently(kindVideo ? 1 : 0);
        applyKindChrome();
        applyViewMode();
        applyChrome();
        renderLists();
        syncFromController();
        updateEmptyState();

        // 分栏宽度只能在实测到根布局宽度之后才能算：拿到尺寸就立即补一次，
        // 之后每次尺寸变化（状态栏显隐、分屏、旋转）都会再进来一次。
        root.getViewTreeObserver().addOnGlobalLayoutListener(globalLayoutListener);

        // 重建后恢复进度：这里只注入位置，真正的 seek 交给控制器在 Surface 重绑后执行。
        // 在 onCreate 直接 seek 是无效的——新 Surface 尚未创建，seek 作用不到视频轨，
        // 反而会让进度先闪回 0，这正是「切全屏从头播放」的直接原因。
        if (pendingSeekMs > 0) {
            int restore = pendingSeekMs;
            pendingSeekMs = -1;
            controller.prepareRebind(restore);
            onProgressChanged(restore, currentTotalMs());
        }

        if (hasStoragePermission()) {
            startScan(false);
        } else {
            requestStoragePermission();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 后台时车机可能已经切过集，回到前台先对齐 UI 与 Session 状态
        syncFromController();
        if (!scanRequested && hasStoragePermission()) {
            startScan(false);
        }
    }

    /**
     * 旋转不再重建 Activity（manifest 里声明了 configChanges）。
     *
     * <p>这是整套改动的关键：Activity 销毁重建时 SurfaceView 会跟着销毁，
     * 播放器必须重新 setSurface 并 seek，画面必然中断几百毫秒。声明 configChanges 后
     * 视图树与 Surface 都留在原地，旋转只变成一次尺寸变化——画面只是被重新缩放。
     *
     * <p>代价是原来「重建时自动重放」的事情要自己做：谁可见、面板多宽、舞台在哪一格。
     * 这些全部收敛在 {@link #applyChrome()} 里。
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyChrome();
        syncFromController();
        scrollToCurrent();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_PAGE, page);
        outState.putBoolean(STATE_KIND_VIDEO, kindVideo);
        outState.putBoolean(STATE_FOLDER_MODE, folderMode);
        outState.putStringArray(STATE_AUDIO_EXPANDED, audioExpanded.toArray(new String[0]));
        outState.putStringArray(STATE_VIDEO_EXPANDED, videoExpanded.toArray(new String[0]));
        outState.putBoolean(STATE_FULLSCREEN, fullscreen);
        outState.putBoolean(STATE_LYRICS, lyricsMode);
        // 保存播放位置：重建后 setSurface 可能把进度归零，需要据此恢复
        MediaItem current = controller.getCurrentItem();
        outState.putInt(STATE_POSITION, current != null && current.isVideo()
                ? controller.getPosition() : -1);
    }

    @Override
    protected void onDestroy() {
        if (root != null) {
            ViewTreeObserver observer = root.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnGlobalLayoutListener(globalLayoutListener);
        }
        if (stageHost != null) stageHost.release();
        if (carKeys != null) carKeys.setListener(null);
        // 控制器与车机按键是进程级单例：旧 Activity 必须无条件摘掉自己，
        // 否则系统回收重建后旧页面仍每 500ms 收到进度回调并操作已失效的 View。
        // clearListener 只清「仍是自己」的那一份，避免旧 onDestroy 晚于新 onCreate 时误清新页面。
        if (controller != null) controller.clearListener(this);
        if (mediaMountReceiver != null) mediaMountReceiver.unregister(this);
        if (root != null) {
            root.removeCallbacks(deferredRescan);
            root.removeCallbacks(scanTimeout);
        }
        // 旋转不停止播放、也不断开车机 Session：只有真正退出界面才释放
        if (isFinishing()) {
            if (legacyMediaReceiver) {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.unregisterMediaButtonEventReceiver(
                            new ComponentName(this, CarMediaButtonReceiver.class));
                }
                legacyMediaReceiver = false;
            }
            if (carSession != null) carSession.close();
            controller.stop();
        }
        super.onDestroy();
    }

    private void bindViews() {
        browsePage = findViewById(R.id.browsePage);
        appBar = findViewById(R.id.appBar);
        videoPane = findViewById(R.id.videoPane);
        miniBar = findViewById(R.id.miniBar);
        playerPage = findViewById(R.id.playerPage);
        playerPanelBody = findViewById(R.id.playerPanelBody);
        playerVisual = findViewById(R.id.playerVisual);

        appTitle = (TextView) findViewById(R.id.appTitle);
        appMeta = (TextView) findViewById(R.id.appMeta);
        emptyText = (TextView) findViewById(R.id.emptyText);
        emptyAction = (TextView) findViewById(R.id.emptyAction);
        btnViewMode = (TextView) findViewById(R.id.btnViewMode);
        folderPath = (TextView) findViewById(R.id.folderPath);

        musicList = (ListView) findViewById(R.id.musicList);
        videoList = (ListView) findViewById(R.id.videoList);

        btnRescan = (ImageButton) findViewById(R.id.btnRescan);
        btnMore = (ImageButton) findViewById(R.id.btnMore);
        btnPlay = (ImageButton) findViewById(R.id.btnPlay);
        btnPrev = (ImageButton) findViewById(R.id.btnPrev);
        btnNext = (ImageButton) findViewById(R.id.btnNext);
        btnShuffle = (ImageButton) findViewById(R.id.btnShuffle);
        btnRepeat = (ImageButton) findViewById(R.id.btnRepeat);
        btnPlayerMore = (ImageButton) findViewById(R.id.btnPlayerMore);
        playerClose = (ImageButton) findViewById(R.id.playerClose);
        playerHeaderLabel = (TextView) findViewById(R.id.playerHeaderLabel);
        miniPlay = (ImageButton) findViewById(R.id.miniPlay);
        miniNext = (ImageButton) findViewById(R.id.miniNext);

        playerTitle = (TextView) findViewById(R.id.playerTitle);
        playerArtist = (TextView) findViewById(R.id.playerArtist);
        playerState = (TextView) findViewById(R.id.playerState);
        playerNext = (TextView) findViewById(R.id.playerNext);
        playerPosition = (TextView) findViewById(R.id.playerPosition);
        playerDuration = (TextView) findViewById(R.id.playerDuration);
        playerSeek = (SeekBar) findViewById(R.id.playerSeek);
        lyricsEmptyText = (TextView) findViewById(R.id.lyricsEmptyText);
        lyricsEmpty = findViewById(R.id.lyricsEmpty);
        lyricsAccess = findViewById(R.id.lyricsAccess);
        playerLyrics = (LyricsView) findViewById(R.id.playerLyrics);

        miniTitle = (TextView) findViewById(R.id.miniTitle);
        miniTime = (TextView) findViewById(R.id.miniTime);
        miniCover = findViewById(R.id.miniCover);
        miniProgress = findViewById(R.id.miniProgress);
        miniRest = findViewById(R.id.miniRest);
        playerCover = findViewById(R.id.playerCover);

        tabs = (TabsBar) findViewById(R.id.tabs);
        root = findViewById(R.id.root);

        if (playerClose != null) {
            playerClose.setImageDrawable(new IconDrawable(IconDrawable.CHEVRON_DOWN,
                    color(R.color.stage_text)));
        }
        if (btnPlayerMore != null) {
            btnPlayerMore.setImageDrawable(new IconDrawable(IconDrawable.MORE,
                    color(R.color.stage_text)));
        }

        miniMotif = new MotifDrawable(UiDimens.dp(this, R.dimen.motif_mini_radius),
                UiDimens.dp(this, R.dimen.motif_hairline), 0f, density);
        miniArtwork = new ArtworkDrawable(UiDimens.dp(this, R.dimen.motif_mini_radius),
                UiDimens.dp(this, R.dimen.motif_hairline), 0f, density);
        if (miniCover != null) miniCover.setBackground(miniMotif);
        playerMotif = new MotifDrawable(UiDimens.dp(this, R.dimen.motif_player_radius),
                UiDimens.dp(this, R.dimen.motif_hairline),
                UiDimens.dp(this, R.dimen.motif_player_ring), density);
        playerArtwork = new ArtworkDrawable(UiDimens.dp(this, R.dimen.motif_player_radius),
                UiDimens.dp(this, R.dimen.motif_hairline),
                UiDimens.dp(this, R.dimen.motif_player_ring), density);
        if (playerCover != null) playerCover.setBackground(playerMotif);

        miniArtPx = getResources().getDimensionPixelSize(R.dimen.cover_mini);
        playerArtPx = getResources().getDimensionPixelSize(R.dimen.cover_big);
    }

    private void setupListeners() {
        tabs.setOnTabSelectedListener(new TabsBar.OnTabSelectedListener() {
            @Override
            public void onTabSelected(int index) {
                setKind(index == 1);
            }
        });

        btnRescan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!hasStoragePermission()) {
                    requestStoragePermission();
                    return;
                }
                startScan(true);
            }
        });

        if (btnMore != null) {
            btnMore.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSettings();
                }
            });
        }

        if (btnViewMode != null) {
            btnViewMode.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setFolderMode(!folderMode);
                }
            });
        }

        AdapterView.OnItemClickListener click = new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                boolean video = parent.getId() == R.id.videoList;
                if (folderMode) {
                    handleFolderClick(video, position);
                } else {
                    playItem(video, position);
                }
            }
        };
        musicList.setOnItemClickListener(click);
        videoList.setOnItemClickListener(click);

        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.togglePlayPause();
            }
        });
        btnPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.playPrev();
            }
        });
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.playNext();
            }
        });
        btnShuffle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.setShuffle(!controller.isShuffle());
                updateShuffleRepeatIcons();
            }
        });
        btnRepeat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.setRepeatMode((controller.getRepeatMode() + 1) % 3);
                updateShuffleRepeatIcons();
            }
        });
        if (btnPlayerMore != null) {
            btnPlayerMore.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPlayerMoreMenu();
                }
            });
        }
        playerSeek.setOnSeekBarChangeListener(this);

        // 封面 ↔ 歌词：轻点封面看歌词，轻点歌词回封面
        if (playerCover != null) {
            playerCover.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleLyrics();
                }
            });
        }
        if (playerLyrics != null) {
            playerLyrics.setListener(new LyricsView.Listener() {
                @Override
                public void onLyricsTap() {
                    setLyricsMode(false);
                }
            });
        }
        if (lyricsAccess != null) {
            lyricsAccess.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    requestAllFilesAccess();
                }
            });
        }
        if (playerClose != null) {
            playerClose.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closePlayer();
                }
            });
        }
        if (miniBar != null) {
            miniBar.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openPlayer();
                }
            });
        }
        if (miniPlay != null) {
            miniPlay.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    controller.togglePlayPause();
                }
            });
        }
        if (miniNext != null) {
            miniNext.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    controller.playNext();
                }
            });
        }

        emptyAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!hasStoragePermission()) {
                    requestStoragePermission();
                } else {
                    startScan(true);
                }
            }
        });
    }

    /**
     * 车机/方向盘/线控媒体键：前台走 dispatchKeyEvent，后台走 MediaSession
     * （API 21+）或静态接收器（API 19/20）。三条入口汇入同一个分发器，
     * 「上一集/下一集」直接复用当前队列，不另做一套播放逻辑。
     */
    private void setupCarKeys() {
        carKeys = CarMediaKeys.getInstance(this);
        carKeys.setListener(new CarMediaKeys.Listener() {
            @Override
            public void onAction(String action) {
                announceFeedback(action);
            }
        });

        ComponentName receiver = new ComponentName(this, CarMediaButtonReceiver.class);
        carSession = CarMediaSession.getInstance(this);
        carSession.open(receiver, carKeys);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            // 老版本只能靠 AudioManager 给静态接收器提优先级
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.registerMediaButtonEventReceiver(receiver);
                legacyMediaReceiver = true;
            }
        }
    }

    /** 按键反馈只做无障碍播报：车机上再弹 Toast 会挡住画面。 */
    private void announceFeedback(String action) {
        MediaItem item = controller.getCurrentItem();
        if (CarMediaKeys.ACTION_NEXT.equals(action)) {
            announce(item == null ? getString(R.string.car_empty)
                    : getString(R.string.car_next, displayTitle(item)));
        } else if (CarMediaKeys.ACTION_PREV.equals(action)) {
            announce(item == null ? getString(R.string.car_empty)
                    : getString(R.string.car_prev, displayTitle(item)));
        } else if (CarMediaKeys.ACTION_PLAY.equals(action)
                || CarMediaKeys.ACTION_TOGGLE.equals(action)) {
            announce(item == null ? getString(R.string.car_empty) : getString(R.string.car_play));
        } else if (CarMediaKeys.ACTION_PAUSE.equals(action)
                || CarMediaKeys.ACTION_STOP.equals(action)) {
            announce(getString(R.string.car_pause));
        } else if (CarMediaKeys.ACTION_FORWARD.equals(action)) {
            announce(getString(R.string.car_forward));
        } else if (CarMediaKeys.ACTION_REWIND.equals(action)) {
            announce(getString(R.string.car_rewind));
        }
    }

    // ---------------------------------------------------------------- 主题与页面

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
    }

    private int color(int resId) {
        return getResources().getColor(resId);
    }

    /**
     * 音乐与视频共用一套浏览层主题，切 tab 只换数据和文案，不换配色。
     *
     * <p>深色只属于沉浸内容区（播放页 / 视频画面），由 playerPage 与 videoStage
     * 自己负责；浏览层若跟着 kindVideo 翻黑，横屏两栏会出现「左黑右黑」的
     * 割裂感，也和原型定稿的浅色浏览区不一致。
     */
    private void applyKindChrome() {
        int surface = color(R.color.surface);
        int primary = color(R.color.text_primary);
        int accent = color(R.color.accent);
        browsePage.setBackgroundColor(surface);
        appBar.setBackgroundColor(surface);
        appTitle.setTextColor(primary);
        appMeta.setTextColor(color(R.color.text_tertiary));
        btnRescan.setImageDrawable(new IconDrawable(IconDrawable.REFRESH, primary));
        if (btnMore != null) {
            btnMore.setImageDrawable(new IconDrawable(IconDrawable.MORE, primary));
        }
        if (btnViewMode != null) {
            btnViewMode.setTextColor(accent);
            btnViewMode.setBackgroundResource(R.drawable.bg_press_light);
        }
        if (folderPath != null) {
            folderPath.setBackgroundColor(color(R.color.surface_2));
            folderPath.setTextColor(color(R.color.text_secondary));
            folderPath.setText(kindVideo ? R.string.folder_path_video : R.string.folder_path_audio);
        }
        musicList.setVisibility(kindVideo ? View.GONE : View.VISIBLE);
        videoPane.setVisibility(kindVideo ? View.VISIBLE : View.GONE);
        emptyText.setTextColor(color(R.color.text_secondary));
        emptyAction.setTextColor(accent);
        updateVideoOverlayMode();
        refreshStage();
    }

    /**
     * 播放页「更多」：只留歌曲信息。
     *
     * <p>随机与循环已常驻到播放按钮那一行（点按即切换），不再收进这里。
     */
    private void showPlayerMoreMenu() {
        if (btnPlayerMore == null || controller == null) return;
        Context themed = new android.view.ContextThemeWrapper(this, R.style.Theme_PlayerLite_Popup);
        PopupMenu menu = new PopupMenu(themed, btnPlayerMore);
        menu.getMenu().add(0, MENU_META, 0, R.string.meta_title);
        menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                switch (item.getItemId()) {
                    case MENU_META:
                        showMetaPanel();
                        return true;
                    default:
                        return false;
                }
            }
        });
        menu.show();
    }

    /** 设置面板：一个浮层，不新增页面；改动即时生效。 */
    private void openSettings() {
        SettingsPanel.show(this, artworkEnabled, new SettingsPanel.Listener() {
            @Override
            public void onArtworkEnabledChanged(boolean enabled) {
                applyArtworkSetting(enabled);
            }
        });
    }

    /**
     * 开关落地：持久化、清位图缓存、重绑列表与播放页封面。
     * 关闭后 {@link ArtworkLoader#load} 直接返回，不会再有读取文件的动作。
     */
    private void applyArtworkSetting(boolean enabled) {
        if (artworkEnabled == enabled) return;
        artworkEnabled = enabled;
        Settings.setArtworkEnabled(this, enabled);
        artworkLoader.clear();
        audioAdapter.setArtworkEnabled(enabled);
        videoAdapter.setArtworkEnabled(enabled);
        MediaItem item = controller.getCurrentItem();
        updateMiniBar(item);
        updatePlayerPage(item);
        if (stageHost != null) stageHost.refreshPoster();
        announce(getString(enabled ? R.string.settings_cover_on : R.string.settings_cover_off));
    }

    private void applyPageVisibility() {
        playerPage.setVisibility(playerPageVisible() ? View.VISIBLE : View.GONE);
    }

    /** 横屏是常驻分栏；竖屏只有打开播放页时才覆盖上来；全屏两者都让位给画面。 */
    private boolean playerPageVisible() {
        if (fullscreen) return false;
        return isLandscape() || page == PAGE_PLAYER;
    }

    private void updateVideoOverlayMode() {
        if (stageHost == null) return;
        boolean video = isVideoCurrent();
        // 视频的控制层只有一套：贴住画面、3 秒淡出。横屏停靠时面板正文让位，
        // 不再出现「面板一套控件、画面上又一套」的重复。
        stageHost.setOverlayEnabled(video);
        stageHost.setFullscreen(fullscreen);

        // 横屏播视频时面板正文（标题/进度/传输键）与顶栏一起收起，把整块右栏
        // 让给画面；控制权交给画面上的浮层，避免两套控件重复。
        boolean hideBody = isLandscape() && video;
        if (playerPanelBody != null) {
            playerPanelBody.setVisibility(hideBody ? View.GONE : View.VISIBLE);
        }
        View topBar = findViewById(R.id.playerTopBar);
        if (topBar != null) {
            topBar.setVisibility(hideBody ? View.GONE : View.VISIBLE);
        }
        if (playerPage != null) {
            int pad = hideBody ? 0
                    : (isLandscape() ? UiDimens.px(this, R.dimen.panel_padding) : 0);
            playerPage.setPadding(pad, pad, pad, pad);
        }
    }

    /** 全屏时连系统栏一起收起：留一条状态栏会让画面上下不对称。 */
    private void applyImmersive(boolean on) {
        View decor = getWindow().getDecorView();
        if (on) {
            // 只收状态栏：车机/模拟器底部导航栏不能可靠隐藏，强行 LAYOUT_HIDE_NAVIGATION
            // 会让根布局延伸到导航栏底下，舞台按 720 铺、可见只有 672，底部控制条被裁。
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    /**
     * 一次把「哪块可见、舞台放在哪、面板多宽」算清楚。
     *
     * <p>旋转、进出全屏、切 tab 都只走这一个入口：Activity 不再重建，原来靠重建
     * 自动完成的事情（重新加载布局、重新决定谁可见）现在必须显式做一遍。
     */
    private void applyChrome() {
        boolean land = isLandscape();

        applyMetrics();
        applyImmersive(fullscreen);
        browsePage.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        playerPage.setVisibility(playerPageVisible() ? View.VISIBLE : View.GONE);
        // 横屏分栏时舞台在右栏，列表顶部的内联槽位没有意义，让出这条高度给列表
        if (stageHost != null) stageHost.setInlineSlotVisible(!land);
        updatePlayerCoverSize(land);
        applySplit();
        updateVideoOverlayMode();
        refreshStage();
        // 旋转后迷你条的显示条件会翻转（横屏不再显示），必须在这里重算一次
        updateMiniBar(controller == null ? null : controller.getCurrentItem());
    }

    /** 当前播放项是不是视频：舞台、面板全屏入口都只对它生效。 */
    private boolean isVideoCurrent() {
        MediaItem item = controller == null ? null : controller.getCurrentItem();
        return item != null && item.isVideo();
    }

    /** 舞台此刻该待的位置：全屏 > 横屏面板 > 竖屏内联，音频与播放页覆盖时收起。 */
    private void refreshStage() {
        if (stageHost == null) return;
        boolean land = isLandscape();
        boolean video = isVideoCurrent();
        if (fullscreen && video) {
            stageHost.setMode(VideoStageHost.MODE_FULL);
            return;
        }
        if (land) {
            // 横屏面板与封面共用视觉区：视频放画面，音频放封面
            stageHost.setMode(video ? VideoStageHost.MODE_PANEL : VideoStageHost.MODE_HIDDEN);
            return;
        }
        // 竖屏内联带属于视频页：即使还没选视频也要露出占位画面，
        // 否则列表上方会凭空少一块，用户看不到「视频会在这里播」
        boolean showInline = kindVideo && page != PAGE_PLAYER;
        stageHost.setMode(showInline ? VideoStageHost.MODE_INLINE : VideoStageHost.MODE_HIDDEN);
    }

    /**
     * 屏幕档位变化后重读尺寸资源。
     *
     * <p>Activity 因 configChanges 不重建，已经 inflate 的 View 不会自己换 dimen；
     * 这里只重设少数结构性尺寸（顶栏、tab、迷你条、面板 padding），列表行由
     * adapter 重新绑定时取新 dimen。舞台几何仍由 {@link #applySplit()} 与
     * {@link #refreshStage()} 按实测坐标处理，不在这里碰 Surface。
     */
    private void applyMetrics() {
        int sw = getResources().getConfiguration().smallestScreenWidthDp;
        int key = sw * 10000 + getResources().getDisplayMetrics().densityDpi;
        if (key == appliedMetricsKey) return;
        appliedMetricsKey = key;

        setViewHeight(appBar, R.dimen.appbar_height);
        setViewHeight(tabs, R.dimen.tabs_height);
        setViewHeight(miniBar, R.dimen.mini_height);
        View playerTopBar = findViewById(R.id.playerTopBar);
        setViewHeight(playerTopBar, R.dimen.appbar_height);

        if (folderPath != null) {
            int padH = UiDimens.px(this, R.dimen.gutter);
            int padV = UiDimens.px(this, R.dimen.folder_path_padding_v);
            folderPath.setPadding(padH, padV, padH, padV);
        }
        if (playerPanelBody != null) {
            int padH = UiDimens.px(this, R.dimen.player_panel_padding_h);
            playerPanelBody.setPadding(padH, playerPanelBody.getPaddingTop(), padH,
                    UiDimens.px(this, R.dimen.gap_md));
        }

        audioAdapter.notifyDataSetChanged();
        videoAdapter.notifyDataSetChanged();
        audioFolderAdapter.notifyDataSetChanged();
        videoFolderAdapter.notifyDataSetChanged();
        if (stageHost != null) stageHost.refreshMetrics();
        appliedSplitWidth = -1;
    }

    private void setViewHeight(View view, int dimenRes) {
        if (view == null) return;
        int height = UiDimens.px(this, dimenRes);
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp == null || lp.height == height) return;
        lp.height = height;
        view.setLayoutParams(lp);
    }

    /**
     * 横屏 36:64 分栏：浏览层占 36、右侧面板占 64；竖屏两块都铺满。
     *
     * <p>比例取自设计稿（音乐与视频共用同一骨架），比原来的 60:40 更强调
     * 正在播放的内容。横竖屏共用一套布局，分栏宽度只能在运行时算；用根布局
     * 的实测宽度而不是屏幕宽度，状态栏/导航栏变化时也不会错位。
     */
    private void applySplit() {
        int total = root.getWidth();
        if (total <= 0) return;
        boolean land = isLandscape();
        if (total == appliedSplitWidth && land == appliedSplitLand) return;
        appliedSplitWidth = total;
        appliedSplitLand = land;

        int browseWidth = land ? Math.round(total * 36f / 100f) : total;
        int panelWidth = land ? total - browseWidth : total;

        FrameLayout.LayoutParams browseParams =
                (FrameLayout.LayoutParams) browsePage.getLayoutParams();
        browseParams.gravity = Gravity.TOP | Gravity.START;
        browseParams.leftMargin = 0;
        browseParams.width = browseWidth;
        browsePage.setLayoutParams(browseParams);

        FrameLayout.LayoutParams pageParams =
                (FrameLayout.LayoutParams) playerPage.getLayoutParams();
        pageParams.gravity = Gravity.TOP | Gravity.START;
        pageParams.leftMargin = land ? browseWidth : 0;
        pageParams.width = panelWidth;
        playerPage.setLayoutParams(pageParams);

        int padding = land ? UiDimens.px(this, R.dimen.panel_padding) : 0;
        playerPage.setPadding(padding, padding, padding, padding);
    }

    /** 分栏面板比整屏窄，封面按横屏尺寸收一号，避免顶到控制栏。 */
    private void updatePlayerCoverSize(boolean land) {
        if (playerCover == null) return;
        int size = getResources().getDimensionPixelSize(
                land ? R.dimen.cover_land : R.dimen.cover_big);
        boolean measured = playerVisual != null && playerVisual.getHeight() > 0;
        int available = measured ? playerVisual.getHeight()
                - 2 * UiDimens.px(this, R.dimen.player_cover_inset) : 0;
        // dimen 是「上限」：小屏上视觉区可能还不到 cover_big 那么高，
        // 直接照搬会让封面压到顶栏和歌名上。实测到高度后按可用空间收一次。
        if (available > 0 && size > available) {
            size = available;
        }
        // 横屏矮屏（320dp 高手机转屏）里正文本身就要占满右栏，
        // 视觉区只剩二三十 dp，再塞封面只会盖住歌名，索性整块收起。
        boolean hide = measured
                && available < UiDimens.px(this, R.dimen.player_cover_min)
                // 歌词模式视觉区让位给 LyricsView：封面必须 GONE。
                // 这里 OR 进 lyricsMode，避免 onGlobalLayout 在每次布局
                // 变化时把 updatePlayerPage() 里的 GONE 又复活成 VISIBLE。
                || lyricsMode;
        if (playerCover.getVisibility() != (hide ? View.GONE : View.VISIBLE)) {
            playerCover.setVisibility(hide ? View.GONE : View.VISIBLE);
        }
        if (hide) return;
        ViewGroup.LayoutParams params = playerCover.getLayoutParams();
        if (params.width == size && params.height == size) return;
        params.width = size;
        params.height = size;
        playerCover.setLayoutParams(params);
    }

    private void setKind(boolean video) {
        if (kindVideo == video) {
            applyKindChrome();
            return;
        }
        boolean leavingVideo = kindVideo;
        kindVideo = video;
        tabs.selectSilently(video ? 1 : 0);
        applyKindChrome();

        // 另一个 tab 上没有针对当前媒体的控件（迷你条属音乐页、舞台属视频页），
        // 继续出声会变成“看得见列表、停不下来”的状态，因此跨 tab 一律暂停，
        // 但不销毁播放进度，回到原 tab 一次点击即可继续。
        MediaItem current = controller.getCurrentItem();
        if (current != null && current.isVideo() == leavingVideo
                && controller.getState() == PlaybackController.State.PLAYING) {
            controller.togglePlayPause();
        }

        updateMiniBar(current);
        updateCounts();
        updateEmptyState();
        scrollToCurrent();
    }

    private void openPlayer() {
        page = PAGE_PLAYER;
        applyPageVisibility();
        refreshStage();
        updatePlayerPage(controller.getCurrentItem());
    }

    private void closePlayer() {
        page = PAGE_BROWSE;
        applyPageVisibility();
        refreshStage();
    }

    private void enterFullscreen() {
        MediaItem item = controller.getCurrentItem();
        if (item == null || !item.isVideo()) return;
        fullscreen = true;
        applyChrome();
        // 系统栏收起后根布局要等这一帧结束才拿到最终高度，立刻算会把舞台按旧高度铺，
        // 底部控制条被裁掉一截。补一帧再贴一次槽位。
        root.post(new Runnable() {
            @Override
            public void run() {
                refreshStage();
            }
        });
        if (!isLandscape()) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        }
    }

    private void exitFullscreen() {
        fullscreen = false;
        applyChrome();
        if (isLandscape()) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
    }

    @Override
    public void onFullscreenToggle() {
        if (fullscreen) {
            exitFullscreen();
        } else {
            enterFullscreen();
        }
    }

    /** 前台物理键：媒体键交给分发器，其余（返回、音量、方向键）保持系统行为。 */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (carKeys != null && carKeys.handleKeyEvent(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (fullscreen) {
            exitFullscreen();
            return;
        }
        if (page == PAGE_PLAYER) {
            closePlayer();
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- 播放与列表

    private void playItem(boolean video, int index) {
        List<MediaItem> list = video ? videoItems : audioItems;
        if (index < 0 || index >= list.size()) return;
        if (kindVideo != video) setKind(video);

        boolean sameQueue = queuedList == list && controller.getCurrentIndex() == index;
        if (sameQueue) {
            // 再点一次当前条目 = 暂停/继续，而不是从头重播
            controller.togglePlayPause();
            return;
        }
        // 只有队列真的换了才重建。setPlaylist 会 stopInternal + 清 currentIndex +
        // 通知一次「空队列」，舞台上那一瞬就是「占位图 + 控制条」——同一队列里换一条
        // 视频也会走一遍，表现就是切视频时整块画面闪一下。
        if (queuedList != list) {
            queuedList = list;
            // 静默换队列：紧接着就 playIndex，界面只该收到最终那一条，不必先闪一次空态
            controller.setPlaylist(list, false);
        }
        controller.playIndex(index);
    }

    private void setFolderMode(boolean enabled) {
        if (folderMode == enabled) return;
        folderMode = enabled;
        applyViewMode();
        renderLists();
        updateEmptyState();
        scrollToCurrent();
    }

    /** 列表/文件夹切换只换 adapter，不重建页面；文件夹模式复用同一个 ListView。 */
    private void applyViewMode() {
        if (btnViewMode != null) {
            btnViewMode.setText(folderMode ? R.string.view_mode_list : R.string.view_mode_folder);
            btnViewMode.setContentDescription(getString(folderMode
                    ? R.string.action_view_mode_list : R.string.action_view_mode_folder));
        }
        if (folderPath != null) {
            folderPath.setVisibility(folderMode ? View.VISIBLE : View.GONE);
        }
        if (musicList != null) {
            musicList.setAdapter(folderMode ? audioFolderAdapter : audioAdapter);
            musicList.setFastScrollEnabled(!folderMode);
        }
        if (videoList != null) {
            videoList.setAdapter(folderMode ? videoFolderAdapter : videoAdapter);
            videoList.setFastScrollEnabled(!folderMode);
        }
    }

    private void handleFolderClick(boolean video, int position) {
        FolderAdapter adapter = video ? videoFolderAdapter : audioFolderAdapter;
        FolderAdapter.Row row = adapter.getRow(position);
        if (row == null) return;
        if (row.type == FolderAdapter.ROW_ALL) {
            playFolderAll(video);
        } else if (row.type == FolderAdapter.ROW_FOLDER) {
            toggleFolder(video, row.folder);
        } else if (row.type == FolderAdapter.ROW_TRACK) {
            playFolderTrack(video, row.folder, row.track);
        }
    }

    private void toggleFolder(boolean video, MediaFolder folder) {
        folder.expanded = !folder.expanded;
        Set<String> expanded = video ? videoExpanded : audioExpanded;
        if (folder.expanded) {
            expanded.add(folder.name);
        } else {
            expanded.remove(folder.name);
        }
        FolderAdapter adapter = video ? videoFolderAdapter : audioFolderAdapter;
        adapter.refresh();
    }

    private void playFolderAll(boolean video) {
        List<MediaItem> items = video ? videoItems : audioItems;
        if (items.isEmpty()) return;
        if (kindVideo != video) setKind(video);
        queuedList = items;
        controller.setPlaylist(items, false);
        controller.playIndex(0);
    }

    private void playFolder(MediaFolder folder, boolean video) {
        if (folder == null || folder.tracks.isEmpty()) return;
        if (kindVideo != video) setKind(video);
        queuedList = folder.tracks;
        controller.setPlaylist(folder.tracks, false);
        controller.playIndex(0);
    }

    private void playFolderTrack(boolean video, MediaFolder folder, MediaItem item) {
        if (folder == null || item == null) return;
        int index = folder.indexOf(item.getId());
        if (index < 0) return;
        if (kindVideo != video) setKind(video);

        boolean sameQueue = queuedList == folder.tracks && controller.getCurrentIndex() == index;
        if (sameQueue) {
            controller.togglePlayPause();
            return;
        }
        // 同 playItem：同一个文件夹里换一首不需要拆队列，否则舞台会闪一下空态
        if (queuedList != folder.tracks) {
            queuedList = folder.tracks;
            controller.setPlaylist(folder.tracks);
        }
        controller.playIndex(index);
    }

    private void rebuildFolders() {
        audioFolders.clear();
        audioFolders.addAll(FolderTreeBuilder.build(audioItems, false));
        videoFolders.clear();
        videoFolders.addAll(FolderTreeBuilder.build(videoItems, true));
        applyExpanded(audioFolders, audioExpanded);
        applyExpanded(videoFolders, videoExpanded);
    }

    private static void applyExpanded(List<MediaFolder> folders, Set<String> expanded) {
        for (MediaFolder folder : folders) {
            folder.expanded = expanded.contains(folder.name);
        }
    }

    private static void restoreExpanded(Set<String> target, String[] values) {
        target.clear();
        if (values == null) return;
        for (String value : values) {
            if (value != null) target.add(value);
        }
    }

    private void renderLists() {
        audioAdapter.setItems(audioItems);
        videoAdapter.setItems(videoItems);
        audioFolderAdapter.setFolders(audioFolders);
        videoFolderAdapter.setFolders(videoFolders);
        audioAdapter.setPlayback(boundCurrentId, boundPlaying);
        videoAdapter.setPlayback(boundCurrentId, boundPlaying);
        audioFolderAdapter.setPlayback(boundCurrentId, boundPlaying);
        videoFolderAdapter.setPlayback(boundCurrentId, boundPlaying);
    }

    private void scrollToCurrent() {
        MediaItem item = controller.getCurrentItem();
        if (item == null || item.isVideo() != kindVideo) return;
        if (folderMode) {
            scrollToFolderCurrent(item);
            return;
        }
        List<MediaItem> items = kindVideo ? videoItems : audioItems;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).getId() == item.getId()) {
                ListView list = kindVideo ? videoList : musicList;
                list.setSelection(Math.max(0, i - 1));
                return;
            }
        }
    }

    /** 当前曲目在文件夹列表里时，自动展开所属一级目录并滚到该行。 */
    private void scrollToFolderCurrent(MediaItem item) {
        List<MediaFolder> folders = kindVideo ? videoFolders : audioFolders;
        FolderAdapter adapter = kindVideo ? videoFolderAdapter : audioFolderAdapter;
        Set<String> expanded = kindVideo ? videoExpanded : audioExpanded;
        ListView list = kindVideo ? videoList : musicList;
        for (MediaFolder folder : folders) {
            int row = adapter.findTrackRow(folder, item);
            if (row < 0 && folder.indexOf(item.getId()) >= 0) {
                folder.expanded = true;
                expanded.add(folder.name);
                adapter.refresh();
                row = adapter.findTrackRow(folder, item);
            }
            if (row >= 0) {
                list.setSelection(Math.max(0, row - 1));
                return;
            }
        }
    }

    private void syncFromController() {
        MediaItem item = controller.getCurrentItem();
        boundCurrentId = item == null ? -1L : item.getId();
        boundPlaying = controller.getState() == PlaybackController.State.PLAYING;
        onTrackChanged(item, controller.getCurrentIndex());
        onStateChanged(controller.getState(), null);
        onProgressChanged(controller.getPosition(), controller.getDuration());
    }

    private int currentTotalMs() {
        int duration = controller.getDuration();
        if (duration > 0) return duration;
        MediaItem item = controller.getCurrentItem();
        return item == null ? 0 : item.getDurationMs();
    }

    // ---------------------------------------------------------------- 扫描与权限

    @SuppressLint("NewApi") // requiredPermissions() 在 API 23 以下返回空数组，不会触达新 API
    private boolean hasStoragePermission() {
        for (String permission : requiredPermissions()) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    /**
     * API 19 无运行时权限；API 23+ 用 READ_EXTERNAL_STORAGE；API 33+ 改用分区媒体权限。
     * 高版本常量只在守卫分支内引用，低版本设备不会解析到未知权限。
     */
    private String[] requiredPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{Manifest.permission.READ_MEDIA_AUDIO,
                    Manifest.permission.READ_MEDIA_VIDEO};
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        }
        return new String[0];
    }

    @SuppressLint("NewApi") // requiredPermissions() 在 API 23 以下返回空数组
    private void requestStoragePermission() {
        String[] permissions = requiredPermissions();
        if (permissions.length > 0) {
            requestPermissions(permissions, REQUEST_READ_STORAGE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        if (requestCode == REQUEST_ALL_FILES_ACCESS) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                reloadLyrics();
            } else {
                // 用户拒绝了：告诉他可以去系统设置里手动打开
                offerAllFilesAccessInSettings();
            }
            return;
        }
        if (requestCode == REQUEST_READ_STORAGE) {
            boolean granted = grantResults.length == permissions.length;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    granted = false;
                    break;
                }
            }
            if (granted) {
                permissionDenied = false;
                startScan(true);
            } else {
                permissionDenied = true;
                scanning = false;
                scanRequested = false;
                root.removeCallbacks(deferredRescan);
                root.removeCallbacks(scanTimeout);
                updateCounts();
                updateEmptyState();
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    private void startScan(boolean force) {
        scanRequested = true;
        scanning = true;
        scanFailed = false;
        root.removeCallbacks(deferredRescan);
        root.removeCallbacks(scanTimeout);
        root.postDelayed(scanTimeout, SCAN_TIMEOUT_MS);
        updateCounts();
        updateEmptyState();
        scanner.scan(force, this);
    }

    /** 存储变化不立即重扫：等系统把这一批索引写完，避免扫到半截的媒体库。 */
    private void scheduleRescan() {
        root.removeCallbacks(deferredRescan);
        root.postDelayed(deferredRescan, MEDIA_CHANGE_DEBOUNCE_MS);
    }

    /** 存储设备接入 / 弹出、系统媒体扫描完成时：强制重扫并按需提示用户。 */
    private void setupMediaMountReceiver() {
        mediaMountReceiver = new MediaMountReceiver(new MediaMountReceiver.Listener() {
            @Override
            public void onStorageChanged(boolean removed, String path) {
                handleStorageChanged(removed, path);
            }

            @Override
            public void onMediaScanFinished() {
                if (hasStoragePermission()) scheduleRescan();
            }
        });
        // 跟随整个页面存活期注册，而不是 onResume/onPause：播放中插拔卡最常见的
        // 场景是后台听音乐——那时 Activity 已 onPause 但未销毁，若随前台注销就收不到。
        mediaMountReceiver.register(this);
    }

    private void handleStorageChanged(boolean removed, String path) {
        if (!hasStoragePermission()) return;
        // 弹出设备：如果当前播放的文件就在这张卡上，停止播放并提示，避免对着
        // 一个已经不存在的 Uri 继续播（解码器随即报错、画面黑屏）。
        if (removed && path != null && currentItemOnVolume(path)) {
            controller.stop();
            showStorageToast(getString(R.string.storage_ejected_playing));
        } else {
            showStorageToast(getString(removed
                    ? R.string.storage_removed : R.string.storage_mounted));
        }
        scheduleRescan();
    }

    /** 当前播放项的文件路径是否落在被弹出的卷上。路径为空时保守地认为「是」。 */
    private boolean currentItemOnVolume(String volumePath) {
        MediaItem current = controller.getCurrentItem();
        if (current == null) return false;
        String filePath = current.getFilePath();
        if (filePath == null || filePath.isEmpty()) return true;
        String volume = volumePath.endsWith("/") ? volumePath : volumePath + "/";
        return filePath.startsWith(volume);
    }

    /** 插拔卡短时间内系统会连发多条广播，节流避免连续弹 Toast 盖住屏幕。 */
    private void showStorageToast(String message) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastStorageToastMs < 1500L) return;
        lastStorageToastMs = now;
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onScanResult(List<MediaItem> audio, List<MediaItem> video) {
        root.removeCallbacks(scanTimeout);
        scanFailed = false;
        audioItems.clear();
        audioItems.addAll(audio);
        videoItems.clear();
        videoItems.addAll(video);
        scanning = false;
        scanned = true;
        permissionDenied = false;
        queuedList = null;
        rebuildFolders();
        renderLists();
        updateCounts();
        updateEmptyState();
        // 扫描前列表页显示空态，扫描后如果当前项仍在队列里，需要重新对齐
        updateMiniBar(controller.getCurrentItem());
    }

    @Override
    public void onScanError(String message, boolean permissionIssue) {
        root.removeCallbacks(scanTimeout);
        scanning = false;
        // 只有真正的权限失败才走「授予权限」，其它（投影不兼容、数据库异常等）
        // 一律当作可重试的扫描失败，避免误导用户去授权一个本就不需要授权的错误。
        scanned = permissionIssue;
        scanFailed = !permissionIssue;
        permissionDenied = permissionIssue;
        audioItems.clear();
        videoItems.clear();
        audioFolders.clear();
        videoFolders.clear();
        renderLists();
        updateCounts();
        emptyText.setText(permissionIssue && message != null && !message.isEmpty()
                ? message : getString(R.string.scan_failed_hint));
        emptyAction.setText(permissionIssue ? R.string.action_grant : R.string.action_rescan);
        emptyAction.setVisibility(View.VISIBLE);
        findViewById(R.id.emptyState).setVisibility(View.VISIBLE);
    }

    private void updateCounts() {
        if (scanning) {
            appMeta.setText(R.string.scanning);
            return;
        }
        if (!scanned) {
            appMeta.setText(R.string.count_empty);
            return;
        }
        appMeta.setText(kindVideo
                ? getString(R.string.count_video, videoItems.size())
                : getString(R.string.count_audio, audioItems.size()));
    }

    private void updateEmptyState() {
        List<MediaItem> items = kindVideo ? videoItems : audioItems;
        boolean show = !scanning && items.isEmpty();
        View empty = findViewById(R.id.emptyState);
        empty.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;

        if (permissionDenied) {
            emptyText.setText(R.string.scan_denied);
            emptyAction.setText(R.string.action_grant);
            emptyAction.setVisibility(View.VISIBLE);
        } else if (scanFailed) {
            // 超时或扫描失败：明确报「失败可重试」，而不是误报成「没有找到媒体」
            emptyText.setText(R.string.scan_failed_hint);
            emptyAction.setText(R.string.action_rescan);
            emptyAction.setVisibility(View.VISIBLE);
        } else if (scanned) {
            emptyText.setText(R.string.scan_empty);
            emptyAction.setText(R.string.action_rescan);
            emptyAction.setVisibility(View.VISIBLE);
        } else {
            emptyText.setText(R.string.scanning);
            emptyAction.setVisibility(View.GONE);
        }
    }

    // ---------------------------------------------------------------- 控制器回调

    @Override
    public void onTrackChanged(MediaItem item, int index) {
        boundCurrentId = item == null ? -1L : item.getId();
        audioAdapter.setPlayback(boundCurrentId, boundPlaying);
        videoAdapter.setPlayback(boundCurrentId, boundPlaying);
        audioFolderAdapter.setPlayback(boundCurrentId, boundPlaying);
        videoFolderAdapter.setPlayback(boundCurrentId, boundPlaying);

        stageHost.bindItem(item);
        updateMiniBar(item);
        updatePlayerPage(item);
        updateVideoOverlayMode();
        updateCarSession();
        loadTrackInfo(item);
        if (item != null) {
            announce(getString(R.string.item_desc_playing, item.getTitle()));
        }
    }

    // ---------------------------------------------------------------- 元信息与歌词

    /**
     * 换歌时解析元信息、找歌词。
     *
     * <p>两件事都放后台：读标签要碰文件，找歌词要列目录，
     * 放在主线程会让切歌卡一下。
     */
    private void loadTrackInfo(MediaItem item) {
        if (item == null || item.isVideo()) {
            boundItemKey = "";
            currentMeta = null;
            currentLyrics = null;
            lyricsSource = "";
            lyricsStatus = LyricsLoader.STATUS_NONE;
            return;
        }
        final String key = itemKey(item);
        boundItemKey = key;
        metaStore.load(item, new SongMetaStore.Callback() {
            @Override
            public void onMeta(MediaItem loaded, SongMeta meta) {
                if (!key.equals(boundItemKey)) return; // 已经切歌了
                currentMeta = meta;
                updatePlayerPage(controller.getCurrentItem());
                updateMiniBar(controller.getCurrentItem());
                updateCarSession(); // 标签解析完后车机标题才换成真正的歌名
                loadLyrics(loaded, meta, key);
            }
        });
    }

    private void loadLyrics(final MediaItem item, final SongMeta meta, final String key) {
        lyricsLoader.load(item, meta, new LyricsLoader.Callback() {
            @Override
            public void onLyrics(int status, Lyrics lyrics, String source) {
                if (!key.equals(boundItemKey)) return;
                lyricsStatus = status;
                currentLyrics = lyrics;
                lyricsSource = source == null ? "" : source;
                if (playerLyrics != null) playerLyrics.setLyrics(lyrics);
                updatePlayerPage(controller.getCurrentItem());
            }
        });
    }

    /** 封面与歌词互斥切换。 */
    private void toggleLyrics() {
        MediaItem item = controller.getCurrentItem();
        if (item == null || item.isVideo()) return;
        setLyricsMode(!lyricsMode);
    }

    private void setLyricsMode(boolean mode) {
        if (lyricsMode == mode) return;
        lyricsMode = mode;
        if (playerLyrics != null && currentLyrics != null) {
            playerLyrics.setLyrics(currentLyrics);
        }
        updatePlayerPage(controller.getCurrentItem());
    }

    /** 打开「歌曲信息」浮层。 */
    private void showMetaPanel() {
        MediaItem item = controller.getCurrentItem();
        if (item == null || currentMeta == null) return;
        MetaPanel.show(this, currentMeta, lyricsSource, currentTotalMs(), item.getFilePath());
    }

    /**
     * 申请「所有文件访问」权限。
     *
     * <p>Android 11 起，.lrc 这类非媒体文件只有拿到这个权限才读得到；
     * 它属于敏感权限，必须由用户主动触发，不能在启动时弹。
     */
    @SuppressLint("NewApi")
    private void requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            // Android 10 及以前有读存储权限就能读同级目录
            reloadLyrics();
            return;
        }
        requestPermissions(new String[]{Manifest.permission.MANAGE_EXTERNAL_STORAGE},
                REQUEST_ALL_FILES_ACCESS);
    }

    private void reloadLyrics() {
        MediaItem item = controller.getCurrentItem();
        if (item == null || item.isVideo()) return;
        String key = itemKey(item);
        loadLyrics(item, currentMeta, key);
    }

    /** 拒绝之后的退路：把用户送到系统「所有文件访问」设置页。 */
    @SuppressLint("NewApi")
    private void offerAllFilesAccessInSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        try {
            Intent intent = new Intent(
                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.lyrics_needs_access, Toast.LENGTH_LONG).show();
        }
    }

    private static String itemKey(MediaItem item) {
        return (item.isVideo() ? "v" : "a") + item.getId();
    }

    @Override
    public void onStateChanged(PlaybackController.State state, String message) {
        boundPlaying = state == PlaybackController.State.PLAYING;
        audioAdapter.setPlayback(boundCurrentId, boundPlaying);
        videoAdapter.setPlayback(boundCurrentId, boundPlaying);
        audioFolderAdapter.setPlayback(boundCurrentId, boundPlaying);
        videoFolderAdapter.setPlayback(boundCurrentId, boundPlaying);
        stageHost.onState(state);
        if (state == PlaybackController.State.ERROR) {
            // 探测到的封装/编码由控制器给出，舞台错误遮罩补一行「为什么放不了」
            stageHost.showErrorDetail(controller.getLastErrorDetail());
        }

        MediaItem item = controller.getCurrentItem();
        updatePlayerPage(item);
        updateMiniBar(item);
        updatePlayIcons(state);
        updateVideoOverlayMode();

        if (state == PlaybackController.State.ERROR && message != null) {
            // 失败原因（缺解码器 / 文件损坏 / 读不到）必须说出来，只写「播放失败」等于没说
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        }
        if (message != null) {
            announce(message);
        } else if (state == PlaybackController.State.ENDED) {
            announce(getString(R.string.state_ended));
        }
        updateCarSession();
    }

    @Override
    public void onProgressChanged(int position, int duration) {
        int total = duration > 0 ? duration : currentTotalMs();
        int totalSeconds = Math.max(1, total / 1000);
        if (playerSeek.getMax() != totalSeconds) {
            playerSeek.setMax(totalSeconds);
        }
        // 一条进度里有三处要用同一对时间文本，只格式化一次
        String positionText = TimeFormatter.format(position);
        String totalText = TimeFormatter.format(total);
        if (!seekDragging) {
            playerSeek.setProgress(Math.max(0, Math.min(position / 1000, totalSeconds)));
            playerPosition.setText(positionText);
        }
        if (lastDurationTextMs != total) {
            playerDuration.setText(totalText);
            lastDurationTextMs = total;
        }

        if (miniTime != null) {
            miniTime.setText(getString(R.string.time_pair, positionText, totalText));
            applyMiniProgress(total > 0 ? (float) position / total : 0f);
        }
        if (playerLyrics != null && currentLyrics != null) {
            playerLyrics.setPosition(position);
        }
        stageHost.onProgress(position, total);
        // 进度回调已经拿到这两个值，别再向控制器要一次（同步 binder 调用）
        updateCarSession(position, total);
    }

    @Override
    public void onFirstFrame() {
        stageHost.onFirstFrame();
    }

    @Override
    public void onVideoSizeChanged(int width, int height) {
        stageHost.onVideoSize(width, height);
    }

    // ---------------------------------------------------------------- 视图刷新

    private void updatePlayIcons(PlaybackController.State state) {
        boolean playing = state == PlaybackController.State.PLAYING;
        if (iconPlayDark == null) {
            int onDark = color(R.color.stage_text);
            int onLight = color(R.color.text_primary);
            iconPlayDark = new IconDrawable(IconDrawable.PLAY, onDark);
            iconPauseDark = new IconDrawable(IconDrawable.PAUSE, onDark);
            iconPlayLight = new IconDrawable(IconDrawable.PLAY, onLight);
            iconPauseLight = new IconDrawable(IconDrawable.PAUSE, onLight);
            iconPrevDark = new IconDrawable(IconDrawable.PREV, onDark);
            iconNextDark = new IconDrawable(IconDrawable.NEXT, onDark);
            iconNextLight = new IconDrawable(IconDrawable.NEXT, onLight);
        }
        // 一次状态通知里这里会被调用三次（播放页 / 迷你条 / onStateChanged 兜底）
        if (lastPlayIconsPlaying != null
                && lastPlayIconsPlaying.booleanValue() == playing) return;
        lastPlayIconsPlaying = playing;

        btnPlay.setImageDrawable(playing ? iconPauseDark : iconPlayDark);
        btnPlay.setContentDescription(getString(playing ? R.string.action_pause
                : R.string.action_play));
        if (miniPlay != null) {
            miniPlay.setImageDrawable(playing ? iconPauseLight : iconPlayLight);
            miniPlay.setContentDescription(getString(playing ? R.string.action_pause
                    : R.string.action_play));
        }
        if (miniNext != null) {
            miniNext.setImageDrawable(iconNextLight);
            miniNext.setContentDescription(getString(R.string.action_next));
        }
        btnPrev.setImageDrawable(iconPrevDark);
        btnNext.setImageDrawable(iconNextDark);
    }

    /**
     * 播放按钮那行的随机 / 循环两个常驻开关：开态用强调色，关态用普通文字色；
     * 循环在「顺序 / 列表 / 单曲」间循环，图标与无障碍描述同步切换。
     */
    private void updateShuffleRepeatIcons() {
        if (btnShuffle == null || btnRepeat == null || controller == null) return;
        int on = color(R.color.accent);
        int off = color(R.color.stage_text);

        boolean shuffle = controller.isShuffle();
        btnShuffle.setImageDrawable(new IconDrawable(IconDrawable.SHUFFLE,
                shuffle ? on : off));
        btnShuffle.setContentDescription(getString(shuffle
                ? R.string.action_shuffle_on : R.string.action_shuffle));

        int repeat = controller.getRepeatMode();
        int repeatIcon = repeat == PlaybackController.REPEAT_ONE
                ? IconDrawable.REPEAT_ONE : IconDrawable.REPEAT;
        btnRepeat.setImageDrawable(new IconDrawable(repeatIcon,
                repeat == PlaybackController.REPEAT_OFF ? off : on));
        btnRepeat.setContentDescription(getString(
                repeat == PlaybackController.REPEAT_ONE ? R.string.action_repeat_one
                        : repeat == PlaybackController.REPEAT_ALL ? R.string.action_repeat_all
                        : R.string.action_repeat));
    }

    /**
     * 迷你条与播放页共用一套封面绑定：先看内存缓存，没有就先画几何封面再去取，
     * 取不到（或开关关闭）就一直用几何封面。迟到结果要确认仍是当前条目才应用。
     */
    private void bindCover(final View host, final ArtworkDrawable artwork,
                           final MotifDrawable motif, final MediaItem item, int targetPx) {
        if (host == null || item == null) return;

        Bitmap cached = artworkEnabled ? artworkLoader.cached(item, targetPx) : null;
        if (cached != null) {
            artwork.setBitmap(cached);
            swapCover(host, artwork);
            return;
        }

        artwork.setBitmap(null);
        motif.setMediaId(item.getId());
        swapCover(host, motif);
        if (!artworkEnabled) return;

        final long id = item.getId();
        final boolean video = item.isVideo();
        artworkLoader.load(item, targetPx, new ArtworkLoader.Callback() {
            @Override
            public void onLoaded(long loadedId, Bitmap bitmap) {
                MediaItem now = controller.getCurrentItem();
                // 取图期间可能已经切歌，迟到的结果不能盖到新封面上
                if (bitmap == null || now == null || now.getId() != loadedId
                        || now.isVideo() != video) return;
                artwork.setBitmap(bitmap);
                swapCover(host, artwork);
            }
        });
    }

    private static void swapCover(View host, Drawable target) {
        if (host.getBackground() != target) host.setBackground(target);
    }

    private void updateMiniBar(MediaItem item) {
        if (miniBar == null) return;
        // 横屏右栏是常驻主控区，迷你条再出现就是第二个播放控制源
        boolean show = !isLandscape() && !kindVideo && item != null && !item.isVideo();
        miniBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        bindCover(miniCover, miniArtwork, miniMotif, item, miniArtPx);
        miniTitle.setText(displayTitle(item));
        int position = controller.getPosition();
        int total = currentTotalMs();
        miniTime.setText(getString(R.string.time_pair, TimeFormatter.format(position),
                TimeFormatter.format(total)));
        applyMiniProgress(total > 0 ? (float) position / total : 0f);
        updatePlayIcons(controller.getState());
    }

    /** 用两段权重模拟进度线，避免在 4.4 上给 ProgressBar 单独做一套样式。 */
    private void applyMiniProgress(float fraction) {
        if (miniProgress == null || miniRest == null) return;
        float played = Math.max(0f, Math.min(1f, fraction));
        LinearLayout.LayoutParams playedParams =
                (LinearLayout.LayoutParams) miniProgress.getLayoutParams();
        LinearLayout.LayoutParams restParams =
                (LinearLayout.LayoutParams) miniRest.getLayoutParams();
        // 权重以千分位表达，避免浮点误差让 0% / 100% 时线消失
        playedParams.weight = Math.round(played * 1000f);
        restParams.weight = Math.round((1f - played) * 1000f);
        miniProgress.setLayoutParams(playedParams);
        miniRest.setLayoutParams(restParams);
    }

    private void updatePlayerPage(MediaItem item) {
        if (playerPage == null) return;
        boolean hasItem = item != null;
        boolean videoItem = hasItem && item.isVideo();
        boolean audioItem = hasItem && !videoItem;

        if (playerCover != null) {
            // 横屏面板里舞台与封面共用同一块空间：视频放画面，音频放封面；
            // 歌词模式下封面让位给歌词
            playerCover.setVisibility(!hasItem || (isLandscape() && videoItem) || lyricsMode
                    ? View.GONE : View.VISIBLE);
        }

        if (hasItem) {
            if (!lyricsMode) {
                bindCover(playerCover, playerArtwork, playerMotif, item, playerArtPx);
            }
            playerTitle.setText(displayTitle(item));
            playerArtist.setText(displaySubtitle(item));
        } else {
            playerTitle.setText(R.string.state_idle);
            playerArtist.setText("");
        }

        updateLyricsViews(audioItem);

        PlaybackController.State state = controller.getState();
        if (playerHeaderLabel != null) {
            // 顶栏写「正在播放」而中间写着「播放失败」会自相矛盾，失败时改成「无法播放」
            playerHeaderLabel.setText(state == PlaybackController.State.ERROR
                    ? R.string.now_playing_failed : R.string.now_playing);
        }
        // 正常播放/暂停不再单独写一条状态：主键字形已经说明一切；
        // 只有准备中、失败、播完这类需要解释的状态才补一条，避免右栏信息过载
        boolean abnormal = state == PlaybackController.State.PREPARING
                || state == PlaybackController.State.ERROR
                || state == PlaybackController.State.ENDED;
        if (playerState != null) {
            playerState.setVisibility(abnormal ? View.VISIBLE : View.GONE);
            if (abnormal) {
                playerState.setText(stateLabel(state));
                playerState.setTextColor(color(state == PlaybackController.State.ERROR
                        ? R.color.error : R.color.stage_text_faint));
            }
        }
        updateNextLine(hasItem);
        playerSeek.setEnabled(hasItem);

        updatePlayIcons(state);
        updateShuffleRepeatIcons();
        // 换的是音频还是视频，决定舞台该不该出现、该在哪一格
        refreshStage();
    }

    /** 标题优先用文件里的标签，媒体库的标题只在没有标签时兜底。 */
    private String displayTitle(MediaItem item) {
        if (currentMeta != null && currentMeta.getTitle().length() > 0) {
            return currentMeta.getTitle();
        }
        return item.getTitle();
    }

    /** 副标题：标签里的「歌手 · 专辑」，没有标签才用媒体库那一行。 */
    private String displaySubtitle(MediaItem item) {
        if (currentMeta != null) {
            StringBuilder sb = new StringBuilder();
            if (currentMeta.getArtist().length() > 0) sb.append(currentMeta.getArtist());
            if (currentMeta.getAlbum().length() > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(currentMeta.getAlbum());
            }
            if (sb.length() > 0) return sb.toString();
        }
        return item.getSubtitle();
    }

    /**
     * 「下一首」一行：只显示顺序上的下一项，没有就整行收起。
     *
     * <p>不展开完整队列——右栏一屏只留一个主角，队列详情在列表里已经能看到。
     */
    private void updateNextLine(boolean hasItem) {
        if (playerNext == null) return;
        MediaItem next = null;
        List<MediaItem> list = controller.getPlaylist();
        int idx = controller.getCurrentIndex();
        if (list != null && idx >= 0 && idx + 1 < list.size()) {
            next = list.get(idx + 1);
        }
        if (hasItem && next != null) {
            playerNext.setText(getString(R.string.next_up, next.getTitle()));
            playerNext.setVisibility(View.VISIBLE);
        } else {
            playerNext.setText("");
            playerNext.setVisibility(View.GONE);
        }
    }

    /** 歌词视图的三种状态：有歌词、没歌词、缺权限。 */
    private void updateLyricsViews(boolean audioItem) {
        boolean showLyrics = audioItem && lyricsMode;
        if (playerLyrics != null) {
            playerLyrics.setVisibility(showLyrics ? View.VISIBLE : View.GONE);
            // 歌词视图可点（轻点回到封面），TalkBack 需要读出这个可做的事
            playerLyrics.setContentDescription(getString(R.string.lyrics_open_hint));
            // 重复 setLyrics 会把滚动位置清零，只有换歌时才真正重设
            if (showLyrics && currentLyrics != null && playerLyrics.getLyrics() != currentLyrics) {
                playerLyrics.setLyrics(currentLyrics);
            }
        }

        if (lyricsEmpty == null) return;
        boolean empty = showLyrics && (currentLyrics == null || currentLyrics.isEmpty());
        lyricsEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (!empty) return;

        boolean needAccess = lyricsStatus == LyricsLoader.STATUS_NEEDS_ACCESS;
        if (lyricsEmptyText != null) {
            lyricsEmptyText.setText(needAccess ? getString(R.string.lyrics_needs_access)
                    : getString(R.string.lyrics_none) + "\n" + getString(R.string.lyrics_none_hint));
        }
        if (lyricsAccess != null) {
            lyricsAccess.setVisibility(needAccess ? View.VISIBLE : View.GONE);
            if (needAccess) lyricsAccess.setText(R.string.lyrics_access_action);
        }
    }

    private String stateLabel(PlaybackController.State state) {        switch (state) {
            case PREPARING:
                return getString(R.string.state_preparing);
            case PLAYING:
                return getString(R.string.state_playing);
            case PAUSED:
                return getString(R.string.state_paused);
            case ENDED:
                return getString(R.string.state_ended);
            case ERROR:
                return getString(R.string.state_error);
            case IDLE:
            default:
                return getString(R.string.state_idle);
        }
    }

    /** 把当前条目、状态、进度同步给车机屏幕；元数据与进度在 Session 内部有节流。 */
    private void updateCarSession() {
        updateCarSession(-1, -1);
    }

    /** 进度回调里已有现成数值，传下来省掉两次同步 binder 查询。 */
    private void updateCarSession(int positionMs, int durationMs) {
        if (carSession == null) return;
        MediaItem item = controller.getCurrentItem();
        String title = item == null ? "" : displayTitle(item);
        String artist = item == null ? "" : displaySubtitle(item);
        String album = item == null || currentMeta == null ? "" : currentMeta.getAlbum();
        Bitmap artwork = artworkEnabled && item != null
                ? artworkLoader.cached(item, playerArtPx) : null;
        int position = positionMs >= 0 ? positionMs : controller.getPosition();
        int total = durationMs > 0 ? durationMs : currentTotalMs();
        carSession.update(title, artist, album, item != null && item.isVideo(),
                total, artwork, controller.getState(), position);
    }

    /** 状态变化写入无障碍播报，不只靠视觉变化。 */
    private void announce(String text) {
        if (text == null || text.length() == 0) return;
        View root = findViewById(android.R.id.content);
        if (root != null) root.announceForAccessibility(text);
    }

    // ---------------------------------------------------------------- 播放页进度

    @Override
    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
        if (!fromUser) return;
        playerPosition.setText(TimeFormatter.format(progress * 1000));
    }

    @Override
    public void onStartTrackingTouch(SeekBar seekBar) {
        seekDragging = true;
    }

    @Override
    public void onStopTrackingTouch(SeekBar seekBar) {
        seekDragging = false;
        controller.seekTo(seekBar.getProgress() * 1000);
        playerPosition.setText(TimeFormatter.format(seekBar.getProgress() * 1000));
    }

}
