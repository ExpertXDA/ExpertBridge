"""Reproducible framebuffer invariants. Never uses an illustration or a generated reference image."""
from pathlib import Path
from PIL import Image,ImageChops
import argparse,json,hashlib
p=argparse.ArgumentParser();p.add_argument('--prefix',required=True);p.add_argument('--folder');a=p.parse_args()
root=Path(__file__).resolve().parents[1];folder=Path(a.folder) if a.folder else root/'evidence';checks={};inputs={}
def frame(step):
 file=folder/'screens'/(a.prefix+'-'+step+'.png');inputs[str(file)]=hashlib.sha256(file.read_bytes()).hexdigest();return Image.open(file).convert('RGB')
def mask(image,box):return image.crop(box).point(lambda pixel:255 if pixel>180 else 0).convert('RGB')
def white_mask(image,box):
 crop=image.crop(box);out=Image.new('1',crop.size);out.putdata([min(pixel)>180 for pixel in crop.getdata()]);return out
accent=(121,223,255);border=(72,70,92)
if a.prefix.startswith('slot-proof-'):
 before=frame('02-inventory');after=frame('03-stored');reopened=frame('03a-reopened-with-item')
 checks['canvas']=before.size==after.size==reopened.size==(854,480)
 checks['custom_slot_border_is_at_declared_hitbox']=all(after.getpixel((x,62))==accent for x in range(14,54))
 checks['read_only_group_is_distinct_and_disabled']=after.getpixel((14,138))==(114,107,130)
 box=(18,66,50,98);checks['actual_item_drawn_after_server_transfer']=len(set(after.crop(box).getdata()))>10 and ImageChops.difference(before.crop(box),after.crop(box)).getbbox() is not None
 checks['item_still_drawn_after_three_reopens']=len(set(reopened.crop(box).getdata()))>10
 checks['vanilla_inventory_border_unchanged']=ImageChops.difference(before.crop((250,90,256,390)),after.crop((250,90,256,390))).getbbox() is None
elif a.prefix.startswith('ui-radio-'):
 first=frame('02-radio');disabled=frame('03-disabled-option');keyboard=frame('04-keyboard-skip-disabled');end=frame('05-end-selected');home=frame('06-arrow-selection');tooltip=frame('07-wheel-tooltip');mouse=frame('08-mouse-selected');resized=frame('09-resized-radio');reopened=frame('10-reopened-radio')
 checks['canvas']=all(image.size==(854,480) for image in (first,disabled,keyboard,end,home,tooltip,mouse,reopened)) and resized.size==(894,500)
 checks['compact_radio_border_matches_declared_hitbox']=all(first.getpixel((x,172))==border and first.getpixel((x,346))==border for x in range(148,684))
 checks['only_initial_option_is_selected']=first.getpixel((164,218))==accent and all(first.getpixel((164,y))!=accent for y in (254,290,326))
 checks['disabled_option_does_not_change_selection']=disabled.getpixel((164,218))==accent and disabled.getpixel((164,254))!=accent
 checks['keyboard_selection_skips_disabled_row']=keyboard.getpixel((164,290))==accent and keyboard.getpixel((164,218))!=accent
 checks['end_reveals_last_selected_option']=end.getpixel((164,326))==accent and ImageChops.difference(white_mask(first,(182,210,670,338)),white_mask(end,(182,210,670,338))).getbbox() is not None
 checks['arrows_restore_first_selection']=home.getpixel((164,218))==accent
 checks['wheel_does_not_change_server_caption']=ImageChops.difference(white_mask(home,(146,124,446,144)),white_mask(tooltip,(146,124,446,144))).getbbox() is None
 checks['mouse_choice_has_one_selected_dot']=mouse.getpixel((164,218))==accent and all(mouse.getpixel((164,y))!=accent for y in (254,290,326))
 checks['resize_preserves_scrolled_selected_row']=resized.getpixel((184,218))==accent
 checks['reopened_group_reveals_confirmed_choice']=reopened.getpixel((164,326))==accent and ImageChops.difference(white_mask(mouse,(146,124,446,144)),white_mask(reopened,(146,124,446,144))).getbbox() is None
 purple=Image.new('1',tooltip.size);purple.putdata([b>r*1.5 and b>g*1.5 and b>30 for r,g,b in tooltip.getdata()]);box=purple.getbbox();checks['long_label_tooltip_stays_inside_window']=box is not None and box[0]>1 and box[1]>1 and box[2]<tooltip.width-1 and box[3]<tooltip.height-1
 checks['truncated_option_text_stays_inside_control']=not any(min(pixel)>180 for pixel in mouse.crop((688,208,840,236)).getdata())
elif a.prefix.startswith('ui-pages-'):
 first=frame('02-controlled-page');timeout=frame('03-timeout');coalesced=frame('04-coalesced-retry');last=frame('05-recovered-last-page');disabled=frame('06-disabled-ancestor');busy=frame('07-closed-provider-backpressure');recovered=frame('08-recovered-first-page')
 checks['canvas']=all(image.size==(854,480) for image in (first,timeout,coalesced,last,disabled,busy,recovered))
 def error_pixels(image):return sum(r>220 and g<170 and b<170 for r,g,b in image.crop((148,174,680,214)).getdata())
 checks['provider_timeout_draws_error_in_viewport']=error_pixels(timeout)>20 and error_pixels(first)==0
 checks['coalesced_request_keeps_error_visible']=error_pixels(coalesced)>20
 checks['closed_provider_admission_rejection_draws_error']=error_pixels(busy)>20
 checks['settled_retry_replaces_error_with_actual_rows']=error_pixels(last)==0 and white_mask(last,(146,174,670,342)).getbbox() is not None
 checks['last_page_has_different_record_glyphs']=ImageChops.difference(white_mask(first,(146,174,670,342)),white_mask(last,(146,174,670,342))).getbbox() is not None
 checks['recovery_restores_original_first_record_glyphs']=ImageChops.difference(white_mask(first,(146,172,670,188)),white_mask(recovered,(146,172,670,188))).getbbox() is None
 checks['provider_errors_do_not_replace_window_caption']=all(ImageChops.difference(white_mask(first,(146,124,686,144)),white_mask(image,(146,124,686,144))).getbbox() is None for image in (timeout,busy,recovered))
elif a.prefix.startswith('ui-select-'):
 first=frame('02-select');below=frame('03-open-below');disabled=frame('04-disabled-choice');confirmed=frame('05-confirmed-keyboard');last=frame('06-last-options');above=frame('08-open-above');secondary=frame('09-secondary-confirmed');closed=frame('10-escape-closes-popup-only');tooltip=frame('11-scrolled-option-tooltip');wheel=frame('12-wheel-selection-confirmed')
 checks['canvas']=all(image.size==(854,480) for image in (first,below,disabled,confirmed,last,above,secondary,closed,tooltip,wheel))
 resized=folder/'screens'/(a.prefix+'-03b-popup-resized.png')
 if resized.exists():
  image=frame('03b-popup-resized');checks['popup_survives_actual_resize']=image.width>854 and image.height>480 and all(image.getpixel((x,212))==accent and image.getpixel((x,430))==accent for x in range(168,704))
 checks['popup_below_has_bounded_top_and_bottom']=all(below.getpixel((x,212))==accent and below.getpixel((x,394))==accent for x in range(148,684))
 checks['popup_above_stays_inside_viewport']=all(above.getpixel((x,64))==accent and above.getpixel((x,354))==accent for x in range(148,684))
 checks['popup_draws_over_later_siblings']=below.getpixel((300,360)) not in (accent,border) and above.getpixel((300,172)) not in (accent,border)
 checks['disabled_option_has_disabled_text']=sum(max(abs(pixel[i]-value) for i,value in enumerate((118,116,128)))<=2 for pixel in disabled.crop((158,258,680,280)).getdata())>20
 checks['server_selection_changes_caption']=ImageChops.difference(white_mask(first,(146,124,686,144)),white_mask(confirmed,(146,124,686,144))).getbbox() is not None
 checks['end_displays_a_different_page']=ImageChops.difference(white_mask(below,(158,222,670,390)),white_mask(last,(158,222,670,390))).getbbox() is not None
 checks['escape_restores_underlying_content']=ImageChops.difference(white_mask(first,(148,228,682,338)),white_mask(closed,(148,228,682,338))).getbbox() is None
 purple=Image.new('1',tooltip.size);purple.putdata([b>r*1.5 and b>g*1.5 and b>30 for r,g,b in tooltip.getdata()]);box=purple.getbbox();checks['long_option_tooltip_is_visible_inside_window']=box is not None and box[0]>1 and box[1]>1 and box[2]<tooltip.width-1 and box[3]<tooltip.height-1 and sum(b>r*1.5 and b>g*1.5 and b>30 for r,g,b in tooltip.crop((688,198,840,270)).getdata())>10
 checks['wheel_selection_changes_confirmed_value']=ImageChops.difference(white_mask(closed,(146,124,686,144)),white_mask(wheel,(146,124,686,144))).getbbox() is not None
elif a.prefix.startswith('ui-sdk-'):
 first=frame('02-sdk-window');counter=frame('03-sdk-counter');typed=frame('04-sdk-input');updated=frame('05-sdk-server-update');reopened=frame('06-sdk-reopened')
 checks['canvas']=all(image.size==(854,480) for image in (first,counter,typed,updated,reopened))
 checks['standalone_window_compact_hitbox']=all(counter.getpixel((x,168)) in (accent,border) for x in range(168,424))
 checks['independent_server_counter_changed']=ImageChops.difference(white_mask(first,(166,124,686,144)),white_mask(counter,(166,124,686,144))).getbbox() is not None
 checks['second_server_action_changed_counter']=ImageChops.difference(white_mask(counter,(166,124,686,144)),white_mask(updated,(166,124,686,144))).getbbox() is not None
 box=(174,218,184,230)
 checks['typed_value_visible']=white_mask(typed,box).getbbox() is not None
 checks['accepted_value_survives_server_update_and_new_session']=all(ImageChops.difference(white_mask(typed,box),white_mask(image,box)).getbbox() is None for image in (updated,reopened))
 companion=folder/'screens'/(a.prefix+'-07-sdk-independent-companion.png')
 if companion.exists():
  other=frame('07-sdk-independent-companion');returned=frame('08-sdk-returned-primary');checks['second_plugin_has_independent_empty_form']=white_mask(other,box).getbbox() is None and ImageChops.difference(white_mask(updated,(166,124,686,144)),white_mask(other,(166,124,686,144))).getbbox() is not None;checks['first_plugin_state_survives_other_owner']=ImageChops.difference(white_mask(updated,box),white_mask(returned,box)).getbbox() is None and ImageChops.difference(white_mask(updated,(166,124,686,144)),white_mask(returned,(166,124,686,144))).getbbox() is None
 checks['new_session_uses_server_counter']=ImageChops.difference(white_mask(updated,(166,124,686,144)),white_mask(reopened,(166,124,686,144))).getbbox() is None
elif a.prefix.startswith('ui-notes-'):
 first=frame('02-notes');entered=frame('03-entered-multiline');selected=frame('03b-selected-word');resized=frame('04-resized-with-selection');replaced=frame('05-selection-replaced-after-resize');updated=frame('06-notes-after-counter');reopened=frame('07-reopened-notes')
 checks['restored_canvas']=all(image.size==(854,480) for image in (first,entered,selected,replaced,updated,reopened))
 checks['actual_framebuffer_resized']=resized.width>first.width and resized.height>first.height
 checks['multiline_field_matches_declared_bounds']=all(first.getpixel((x,172)) in ((160,160,160),(255,255,255)) for x in range(148,684)) and all(first.getpixel((x,310)) in ((160,160,160),(255,255,255)) for x in range(148,684))
 def blue(image,box):return sum(pixel[2]>180 and pixel[0]<100 and pixel[1]<100 for pixel in image.crop(box).getdata())
 checks['native_word_selection_visible']=blue(selected,(154,198,180,214))>4
 checks['selection_survives_actual_resize']=blue(resized,(174,198,200,214))>4
 checks['replacement_changes_second_line']=ImageChops.difference(white_mask(entered,(154,200,176,214)),white_mask(replaced,(154,200,176,214))).getbbox() is not None
 checks['text_survives_counter_update_and_reopen']=all(ImageChops.difference(white_mask(replaced,box),white_mask(image,box)).getbbox() is None for image in (updated,reopened) for box in ((154,182,176,196),(154,200,164,212)))
 checks['counter_update_drawn']=ImageChops.difference(white_mask(first,(146,124,686,144)),white_mask(updated,(146,124,686,144))).getbbox() is not None
elif a.prefix.startswith('ui-graph-'):
 first=frame('02-graph');selected=frame('03-node-selected');moved=frame('04-server-confirmed-move');zoom=frame('05-local-zoom');pan=frame('06-local-pan');reset=frame('07-local-view-reset')
 checks['canvas']=all(image.size==(854,480) for image in (first,selected,moved,zoom,pan,reset))
 checks['graph_has_visible_bottom_border']=all(moved.getpixel((x,402)) in (accent,border,(209,184,255)) for x in range(148,704))
 checks['initial_node_at_declared_hitbox']=all(first.getpixel((x,208)) in (accent,border) for x in range(172,348))
 checks['confirmed_move_changes_actual_geometry']=all(moved.getpixel((x,258)) in (accent,border) for x in range(252,428)) and moved.getpixel((172,208)) not in (accent,border)
 checks['server_selection_caption_changes']=ImageChops.difference(white_mask(first,(146,124,704,144)),white_mask(selected,(146,124,704,144))).getbbox() is not None
 box=(150,168,700,400)
 checks['wheel_zoom_changes_visible_geometry']=ImageChops.difference(white_mask(moved,box),white_mask(zoom,box)).getbbox() is not None
 checks['middle_drag_actually_pans']=ImageChops.difference(white_mask(zoom,box),white_mask(pan,box)).getbbox() is not None
 checks['home_restores_server_geometry']=ImageChops.difference(white_mask(moved,box),white_mask(reset,box)).getbbox() is None
 checks['graph_content_clipped_above_close_button']=not any(pixel in (accent,border,(137,129,159)) for pixel in pan.crop((146,406,700,420)).getdata())
elif a.prefix.startswith('ui-table-'):
 first=frame('02-table');selected=frame('03-selected-first-row');sorted=frame('04-sorted-descending');last=frame('06-descending-last-page');last_selected=frame('07-selected-last-row')
 checks['canvas']=all(image.size==(854,480) for image in (first,selected,sorted,last,last_selected))
 checks['compact_sort_header_matches_hitbox']=all(first.getpixel((x,124)) in (accent,border) for x in range(148,404))
 checks['first_row_matches_declared_hitbox']=all(first.getpixel((x,168))==border for x in range(148,668))
 checks['server_confirmed_selection_visible']=selected.getpixel((148,184))==accent and first.getpixel((148,184))!=accent
 checks['sort_changes_header_and_first_record']=ImageChops.difference(white_mask(first,(150,126,402,156)),white_mask(sorted,(150,126,402,156))).getbbox() is not None and ImageChops.difference(white_mask(first,(152,174,394,196)),white_mask(sorted,(152,174,394,196))).getbbox() is not None
 checks['last_row_has_declared_border']=all(last.getpixel((x,308))==border for x in range(148,668))
 checks['last_row_server_selection_visible']=last_selected.getpixel((148,320))==accent and last.getpixel((148,320))!=accent
 checks['viewport_clips_following_rows']=not any(pixel in (accent,border) for pixel in last.crop((146,346,668,358)).getdata())
 keyboard=folder/'screens'/(a.prefix+'-03b-keyboard-selected-row.png')
 if keyboard.exists():
  image=frame('03b-keyboard-selected-row');checks['keyboard_selection_moves_to_next_row']=image.getpixel((148,228))==accent and image.getpixel((148,184))!=accent
elif a.prefix.startswith('ui-catalog-'):
 first=frame('02-first-page');last=frame('03-last-page');selected=frame('04-last-record-selected');returned=frame('05-back-to-first-page')
 checks['canvas']=first.size==last.size==selected.size==returned.size==(854,480)
 checks['first_row_at_declared_viewport']=all(first.getpixel((x,172)) in (accent,border) for x in range(148,664))
 checks['last_row_at_declared_hitbox']=all(last.getpixel((x,312)) in (accent,border) for x in range(148,664))
 checks['paged_labels_changed']=ImageChops.difference(white_mask(first,(150,180,662,340)),white_mask(last,(150,180,662,340))).getbbox() is not None
 checks['last_selection_rendered']=ImageChops.difference(white_mask(last,(146,360,686,394)),white_mask(selected,(146,360,686,394))).getbbox() is not None
 checks['home_restores_first_record_glyphs']=ImageChops.difference(white_mask(first,(154,182,654,198)),white_mask(returned,(154,182,654,198))).getbbox() is None
 checks['no_button_or_text_escapes_below_viewport']=not any(min(pixel)>180 or pixel in (accent,border) for pixel in last.crop((146,350,680,358)).getdata())
else:
 before=frame('02-window');after=frame('03-updated-counter');form=frame('04-form');scrolled=frame('05-scrolled')
 checks['canvas']=before.size==after.size==form.size==scrolled.size==(854,480)
 checks['compact_button_top_edge_at_hitbox']=all(after.getpixel((x,120)) in (accent,border) for x in range(148,404))
 checks['field_width_is_130_logical_pixels']=all(min(after.getpixel((x,180)))>100 for x in range(148,404)) and min(after.getpixel((412,180)))<100
 checks['counter_glyphs_changed']=ImageChops.difference(white_mask(before,(146,60,686,96)),white_mask(after,(146,60,686,96))).getbbox() is not None
 checks['unrelated_field_body_unchanged']=ImageChops.difference(before.crop((150,184,402,216)),after.crop((150,184,402,216))).getbbox() is None
 checks['scrolled_last_row_has_matching_hitbox']=all(scrolled.getpixel((x,216)) in (accent,border) for x in range(448,664))
 checks['scroll_children_clipped']=not any(pixel in (accent,border) for pixel in scrolled.crop((446,254,680,262)).getdata())
 extra=folder/'screens'/(a.prefix+'-04b-form-after-counter.png')
 if extra.exists():
  later=frame('04b-form-after-counter');checks['form_glyph_survives_live_counter_update']=ImageChops.difference(white_mask(form,(154,192,164,206)),white_mask(later,(154,192,164,206))).getbbox() is None and white_mask(form,(154,192,164,206)).getbbox() is not None
 if a.prefix.startswith('ui-late-'):
  opened=frame('02-before-close');closed=frame('03-after-late-snapshot');checks['late_snapshot_did_not_reopen_ui']=opened.getpixel((20,0))==accent and closed.getpixel((20,0))!=accent
report={'status':'PASS' if all(checks.values()) else 'FAIL','prefix':a.prefix,'checks':checks,'frame_sha256':inputs,'scope':'854x480 at actual GUI scale 2; declared current demo geometry only, not full adaptive or accessibility acceptance'}
target=folder/(a.prefix+'-geometry.json');target.write_text(json.dumps(report,indent=2),encoding='utf-8');print(json.dumps(report,indent=2));raise SystemExit(0 if all(checks.values()) else 1)
