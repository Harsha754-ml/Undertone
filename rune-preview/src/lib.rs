//! Development-only Android surface used to validate the Rune host.

use rune::tok::{self, type_};
use rune::{App, AppSpec, Cx, El, TextEdit, col, el, text, text_input};

#[derive(Default)]
struct State {
    pressed: bool,
    note: TextEdit,
}

fn view(state: &State, cx: &mut Cx<State>) -> El {
    let palette = tok::theme(cx.system_dark());
    let [top, right, bottom, left] = cx.safe_area();
    let button = el()
        .key("touch-test")
        .role("button")
        .label("Test touch input")
        .focusable(true)
        .w(240.0)
        .h(56.0)
        .center()
        .radius(12.0)
        .fill(palette.card)
        .on_press(|state: &mut State| state.pressed = !state.pressed)
        .child(
            text(if state.pressed {
                "Touch received"
            } else {
                "Test touch input"
            })
            .font(type_::BODY)
            .color(palette.text),
        );
    let input = text_input(&state.note, type_::BODY)
        .key("input-test")
        .label("Test text input")
        .placeholder("Type here", palette.text_secondary)
        .color(palette.text)
        .w(240.0)
        .h(56.0)
        .padding(12.0)
        .radius(12.0)
        .fill(palette.card)
        .on_edit(|state: &mut State| &mut state.note);
    col()
        .w_full()
        .h_full()
        .pt(top)
        .pr(right)
        .pb(bottom.max(cx.keyboard_inset()))
        .pl(left)
        .center()
        .gap(16.0)
        .fill(palette.bg)
        .child(
            text("Undertone · Rune preview")
                .font(type_::TITLE)
                .color(palette.text),
        )
        .child(button)
        .child(input)
}

pub fn start() {
    App::new(AppSpec::new(
        "Undertone Rune preview",
        (360.0, 800.0),
        State::default,
        view,
    ))
    .run();
}

rune::android_main!(start);
