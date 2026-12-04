package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_add
import com.kotlinfoundation.koko.generated.resources.canvas_arrow
import com.kotlinfoundation.koko.generated.resources.canvas_back
import com.kotlinfoundation.koko.generated.resources.canvas_brush
import com.kotlinfoundation.koko.generated.resources.canvas_cancel
import com.kotlinfoundation.koko.generated.resources.canvas_canvas
import com.kotlinfoundation.koko.generated.resources.canvas_clear_selection
import com.kotlinfoundation.koko.generated.resources.canvas_close
import com.kotlinfoundation.koko.generated.resources.canvas_color
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four
import com.kotlinfoundation.koko.generated.resources.canvas_connected
import com.kotlinfoundation.koko.generated.resources.canvas_crop
import com.kotlinfoundation.koko.generated.resources.canvas_crop_reset
import com.kotlinfoundation.koko.generated.resources.canvas_delete
import com.kotlinfoundation.koko.generated.resources.canvas_dice
import com.kotlinfoundation.koko.generated.resources.canvas_disconnected
import com.kotlinfoundation.koko.generated.resources.canvas_download
import com.kotlinfoundation.koko.generated.resources.canvas_draw
import com.kotlinfoundation.koko.generated.resources.canvas_draw_guess
import com.kotlinfoundation.koko.generated.resources.canvas_draw_surface
import com.kotlinfoundation.koko.generated.resources.canvas_duplicate
import com.kotlinfoundation.koko.generated.resources.canvas_edit
import com.kotlinfoundation.koko.generated.resources.canvas_ellipse
import com.kotlinfoundation.koko.generated.resources.canvas_eraser
import com.kotlinfoundation.koko.generated.resources.canvas_eraser_options
import com.kotlinfoundation.koko.generated.resources.canvas_error_close
import com.kotlinfoundation.koko.generated.resources.canvas_export
import com.kotlinfoundation.koko.generated.resources.canvas_export_all
import com.kotlinfoundation.koko.generated.resources.canvas_export_selection
import com.kotlinfoundation.koko.generated.resources.canvas_export_view
import com.kotlinfoundation.koko.generated.resources.canvas_file
import com.kotlinfoundation.koko.generated.resources.canvas_fit
import com.kotlinfoundation.koko.generated.resources.canvas_follow
import com.kotlinfoundation.koko.generated.resources.canvas_following
import com.kotlinfoundation.koko.generated.resources.canvas_font
import com.kotlinfoundation.koko.generated.resources.canvas_fountain_pen
import com.kotlinfoundation.koko.generated.resources.canvas_frame
import com.kotlinfoundation.koko.generated.resources.canvas_frame_hint
import com.kotlinfoundation.koko.generated.resources.canvas_front
import com.kotlinfoundation.koko.generated.resources.canvas_game_artist
import com.kotlinfoundation.koko.generated.resources.canvas_game_back
import com.kotlinfoundation.koko.generated.resources.canvas_game_canvas
import com.kotlinfoundation.koko.generated.resources.canvas_game_finished
import com.kotlinfoundation.koko.generated.resources.canvas_game_gallery
import com.kotlinfoundation.koko.generated.resources.canvas_game_guess
import com.kotlinfoundation.koko.generated.resources.canvas_game_guessed
import com.kotlinfoundation.koko.generated.resources.canvas_game_join
import com.kotlinfoundation.koko.generated.resources.canvas_game_need_players
import com.kotlinfoundation.koko.generated.resources.canvas_game_next
import com.kotlinfoundation.koko.generated.resources.canvas_game_players
import com.kotlinfoundation.koko.generated.resources.canvas_game_remaining
import com.kotlinfoundation.koko.generated.resources.canvas_game_start
import com.kotlinfoundation.koko.generated.resources.canvas_game_submit
import com.kotlinfoundation.koko.generated.resources.canvas_game_wait
import com.kotlinfoundation.koko.generated.resources.canvas_game_watch
import com.kotlinfoundation.koko.generated.resources.canvas_game_word
import com.kotlinfoundation.koko.generated.resources.canvas_games
import com.kotlinfoundation.koko.generated.resources.canvas_group
import com.kotlinfoundation.koko.generated.resources.canvas_grow
import com.kotlinfoundation.koko.generated.resources.canvas_hand
import com.kotlinfoundation.koko.generated.resources.canvas_highlighter
import com.kotlinfoundation.koko.generated.resources.canvas_history
import com.kotlinfoundation.koko.generated.resources.canvas_jump
import com.kotlinfoundation.koko.generated.resources.canvas_leave
import com.kotlinfoundation.koko.generated.resources.canvas_line
import com.kotlinfoundation.koko.generated.resources.canvas_media
import com.kotlinfoundation.koko.generated.resources.canvas_menu_arrange
import com.kotlinfoundation.koko.generated.resources.canvas_menu_done
import com.kotlinfoundation.koko.generated.resources.canvas_menu_huddle_name
import com.kotlinfoundation.koko.generated.resources.canvas_menu_rename
import com.kotlinfoundation.koko.generated.resources.canvas_menu_rotate
import com.kotlinfoundation.koko.generated.resources.canvas_menu_size
import com.kotlinfoundation.koko.generated.resources.canvas_more
import com.kotlinfoundation.koko.generated.resources.canvas_note
import com.kotlinfoundation.koko.generated.resources.canvas_note_hint
import com.kotlinfoundation.koko.generated.resources.canvas_object_eraser
import com.kotlinfoundation.koko.generated.resources.canvas_offline_title
import com.kotlinfoundation.koko.generated.resources.canvas_pass_hosting
import com.kotlinfoundation.koko.generated.resources.canvas_pen
import com.kotlinfoundation.koko.generated.resources.canvas_pencil
import com.kotlinfoundation.koko.generated.resources.canvas_people
import com.kotlinfoundation.koko.generated.resources.canvas_photo
import com.kotlinfoundation.koko.generated.resources.canvas_photo_adjustments
import com.kotlinfoundation.koko.generated.resources.canvas_photo_brightness
import com.kotlinfoundation.koko.generated.resources.canvas_photo_contrast
import com.kotlinfoundation.koko.generated.resources.canvas_photo_cool
import com.kotlinfoundation.koko.generated.resources.canvas_photo_mono
import com.kotlinfoundation.koko.generated.resources.canvas_photo_original
import com.kotlinfoundation.koko.generated.resources.canvas_photo_reset
import com.kotlinfoundation.koko.generated.resources.canvas_photo_saturation
import com.kotlinfoundation.koko.generated.resources.canvas_photo_sepia
import com.kotlinfoundation.koko.generated.resources.canvas_photo_vivid
import com.kotlinfoundation.koko.generated.resources.canvas_photo_warm
import com.kotlinfoundation.koko.generated.resources.canvas_photo_warmth
import com.kotlinfoundation.koko.generated.resources.canvas_pixel_eraser
import com.kotlinfoundation.koko.generated.resources.canvas_read_only_badge
import com.kotlinfoundation.koko.generated.resources.canvas_rectangle
import com.kotlinfoundation.koko.generated.resources.canvas_redo
import com.kotlinfoundation.koko.generated.resources.canvas_region_select
import com.kotlinfoundation.koko.generated.resources.canvas_replay
import com.kotlinfoundation.koko.generated.resources.canvas_replay_exit
import com.kotlinfoundation.koko.generated.resources.canvas_replay_position
import com.kotlinfoundation.koko.generated.resources.canvas_reset_timer
import com.kotlinfoundation.koko.generated.resources.canvas_roll
import com.kotlinfoundation.koko.generated.resources.canvas_rotate_left
import com.kotlinfoundation.koko.generated.resources.canvas_rotate_right
import com.kotlinfoundation.koko.generated.resources.canvas_ruler
import com.kotlinfoundation.koko.generated.resources.canvas_save
import com.kotlinfoundation.koko.generated.resources.canvas_save_draft
import com.kotlinfoundation.koko.generated.resources.canvas_select
import com.kotlinfoundation.koko.generated.resources.canvas_selection_count
import com.kotlinfoundation.koko.generated.resources.canvas_selection_locked
import com.kotlinfoundation.koko.generated.resources.canvas_shapes
import com.kotlinfoundation.koko.generated.resources.canvas_shrink
import com.kotlinfoundation.koko.generated.resources.canvas_start_timer
import com.kotlinfoundation.koko.generated.resources.canvas_sticker
import com.kotlinfoundation.koko.generated.resources.canvas_sticker_hint
import com.kotlinfoundation.koko.generated.resources.canvas_stop_follow
import com.kotlinfoundation.koko.generated.resources.canvas_template_caption
import com.kotlinfoundation.koko.generated.resources.canvas_template_drawing
import com.kotlinfoundation.koko.generated.resources.canvas_template_ideas
import com.kotlinfoundation.koko.generated.resources.canvas_template_note
import com.kotlinfoundation.koko.generated.resources.canvas_template_photo
import com.kotlinfoundation.koko.generated.resources.canvas_templates
import com.kotlinfoundation.koko.generated.resources.canvas_text
import com.kotlinfoundation.koko.generated.resources.canvas_timer
import com.kotlinfoundation.koko.generated.resources.canvas_unavailable
import com.kotlinfoundation.koko.generated.resources.canvas_undo
import com.kotlinfoundation.koko.generated.resources.canvas_ungroup
import com.kotlinfoundation.koko.generated.resources.canvas_vote
import com.kotlinfoundation.koko.generated.resources.canvas_vote_hint
import com.kotlinfoundation.koko.generated.resources.canvas_votes
import com.kotlinfoundation.koko.generated.resources.canvas_width
import com.kotlinfoundation.koko.generated.resources.canvas_write
import com.kotlinfoundation.koko.generated.resources.canvas_zoom_in
import com.kotlinfoundation.koko.generated.resources.canvas_zoom_out
import com.kotlinfoundation.koko.generated.resources.canvas_zoom_percent
import com.kotlinfoundation.koko.generated.resources.huddle_clear
import com.kotlinfoundation.koko.generated.resources.huddle_clear_message
import com.kotlinfoundation.koko.generated.resources.huddle_clear_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal enum class CanvasCopy(
    val resource: StringResource,
) {
    Clear(Res.string.huddle_clear),
    ClearTitle(Res.string.huddle_clear_title),
    ClearMessage(Res.string.huddle_clear_message),
    Replay(Res.string.canvas_replay),
    ReplayExit(Res.string.canvas_replay_exit),
    ReplayPosition(Res.string.canvas_replay_position),
    GameGallery(Res.string.canvas_game_gallery),

    Templates(Res.string.canvas_templates),
    TemplateDrawing(Res.string.canvas_template_drawing),
    TemplatePhoto(Res.string.canvas_template_photo),
    TemplateIdeas(Res.string.canvas_template_ideas),
    TemplateCaption(Res.string.canvas_template_caption),
    TemplateNote(Res.string.canvas_template_note),

    Canvas(Res.string.canvas_canvas),
    Draw(Res.string.canvas_draw),
    Select(Res.string.canvas_select),
    Hand(Res.string.canvas_hand),
    Add(Res.string.canvas_add),
    Undo(Res.string.canvas_undo),
    Redo(Res.string.canvas_redo),
    Pencil(Res.string.canvas_pencil),
    FountainPen(Res.string.canvas_fountain_pen),
    Brush(Res.string.canvas_brush),
    PixelEraser(Res.string.canvas_pixel_eraser),
    ObjectEraser(Res.string.canvas_object_eraser),
    RegionSelect(Res.string.canvas_region_select),
    Ruler(Res.string.canvas_ruler),
    EraserOptions(Res.string.canvas_eraser_options),
    Pen(Res.string.canvas_pen),
    Highlighter(Res.string.canvas_highlighter),
    Eraser(Res.string.canvas_eraser),
    Color(Res.string.canvas_color),
    Width(Res.string.canvas_width),
    Text(Res.string.canvas_text),
    Note(Res.string.canvas_note),
    Photo(Res.string.canvas_photo),
    PhotoAdjustments(Res.string.canvas_photo_adjustments),
    PhotoBrightness(Res.string.canvas_photo_brightness),
    PhotoContrast(Res.string.canvas_photo_contrast),
    PhotoSaturation(Res.string.canvas_photo_saturation),
    PhotoWarmth(Res.string.canvas_photo_warmth),
    PhotoReset(Res.string.canvas_photo_reset),
    PhotoOriginal(Res.string.canvas_photo_original),
    PhotoMono(Res.string.canvas_photo_mono),
    PhotoSepia(Res.string.canvas_photo_sepia),
    PhotoVivid(Res.string.canvas_photo_vivid),
    PhotoCool(Res.string.canvas_photo_cool),
    PhotoWarm(Res.string.canvas_photo_warm),
    Media(Res.string.canvas_media),
    Shapes(Res.string.canvas_shapes),
    File(Res.string.canvas_file),
    Rectangle(Res.string.canvas_rectangle),
    Ellipse(Res.string.canvas_ellipse),
    Line(Res.string.canvas_line),
    Arrow(Res.string.canvas_arrow),
    Frame(Res.string.canvas_frame),
    Vote(Res.string.canvas_vote),
    Timer(Res.string.canvas_timer),
    Dice(Res.string.canvas_dice),
    Sticker(Res.string.canvas_sticker),
    DrawGuess(Res.string.canvas_draw_guess),
    Games(Res.string.canvas_games),
    ConnectFour(Res.string.canvas_connect_four),
    Edit(Res.string.canvas_edit),
    Duplicate(Res.string.canvas_duplicate),
    Delete(Res.string.canvas_delete),
    Group(Res.string.canvas_group),
    Ungroup(Res.string.canvas_ungroup),
    Front(Res.string.canvas_front),
    Back(Res.string.canvas_back),
    RotateLeft(Res.string.canvas_rotate_left),
    RotateRight(Res.string.canvas_rotate_right),
    Grow(Res.string.canvas_grow),
    Shrink(Res.string.canvas_shrink),
    Crop(Res.string.canvas_crop),
    CropReset(Res.string.canvas_crop_reset),
    Font(Res.string.canvas_font),
    People(Res.string.canvas_people),
    Jump(Res.string.canvas_jump),
    Follow(Res.string.canvas_follow),
    StopFollow(Res.string.canvas_stop_follow),
    Following(Res.string.canvas_following),
    Export(Res.string.canvas_export),
    ExportView(Res.string.canvas_export_view),
    ExportSelection(Res.string.canvas_export_selection),
    ExportAll(Res.string.canvas_export_all),
    Size(Res.string.canvas_menu_size),
    Rotate(Res.string.canvas_menu_rotate),
    Arrange(Res.string.canvas_menu_arrange),
    Done(Res.string.canvas_menu_done),
    Rename(Res.string.canvas_menu_rename),
    HuddleName(Res.string.canvas_menu_huddle_name),
    SaveDraft(Res.string.canvas_save_draft),
    History(Res.string.canvas_history),
    Leave(Res.string.canvas_leave),
    More(Res.string.canvas_more),
    Offline(Res.string.canvas_offline_title),
    PassHosting(Res.string.canvas_pass_hosting),
    Close(Res.string.canvas_close),
    Save(Res.string.canvas_save),
    Cancel(Res.string.canvas_cancel),
    Write(Res.string.canvas_write),
    VoteHint(Res.string.canvas_vote_hint),
    NoteHint(Res.string.canvas_note_hint),
    FrameHint(Res.string.canvas_frame_hint),
    StickerHint(Res.string.canvas_sticker_hint),
    Fit(Res.string.canvas_fit),
    ZoomOut(Res.string.canvas_zoom_out),
    ZoomIn(Res.string.canvas_zoom_in),
    Connected(Res.string.canvas_connected),
    Disconnected(Res.string.canvas_disconnected),
    ReadOnlyBadge(Res.string.canvas_read_only_badge),
    SelectionCount(Res.string.canvas_selection_count),
    Download(Res.string.canvas_download),
    Unavailable(Res.string.canvas_unavailable),
    StartTimer(Res.string.canvas_start_timer),
    ResetTimer(Res.string.canvas_reset_timer),
    Roll(Res.string.canvas_roll),
    Votes(Res.string.canvas_votes),
    GameJoin(Res.string.canvas_game_join),
    GameWatch(Res.string.canvas_game_watch),
    GameStart(Res.string.canvas_game_start),
    GameNext(Res.string.canvas_game_next),
    GameBack(Res.string.canvas_game_back),
    GameWord(Res.string.canvas_game_word),
    GameArtist(Res.string.canvas_game_artist),
    GameWait(Res.string.canvas_game_wait),
    GameNeedPlayers(Res.string.canvas_game_need_players),
    GameGuess(Res.string.canvas_game_guess),
    GameSubmit(Res.string.canvas_game_submit),
    GameFinished(Res.string.canvas_game_finished),
    GamePlayers(Res.string.canvas_game_players),
    GameGuessed(Res.string.canvas_game_guessed),
    GameRemaining(Res.string.canvas_game_remaining),
    ZoomPercent(Res.string.canvas_zoom_percent),
    ErrorClose(Res.string.canvas_error_close),
    SelectionLocked(Res.string.canvas_selection_locked),
    ClearSelection(Res.string.canvas_clear_selection),
    GameCanvas(Res.string.canvas_game_canvas),
    DrawSurface(Res.string.canvas_draw_surface),
}

@Composable
internal fun canvasText(
    copy: CanvasCopy,
    vararg args: Any,
): String = stringResource(copy.resource, *args)
