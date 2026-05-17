from pathlib import Path

from pptx import Presentation
from pptx.dml.color import RGBColor
from pptx.enum.shapes import MSO_AUTO_SHAPE_TYPE
from pptx.enum.text import PP_ALIGN, MSO_ANCHOR
from pptx.util import Inches, Pt


OUT_DIR = Path("presentation")
PPTX_PATH = OUT_DIR / "kiara_hackathon_deck.pptx"

SLIDE_W = Inches(13.333)
SLIDE_H = Inches(7.5)

BG = RGBColor(248, 250, 252)
INK = RGBColor(15, 23, 42)
MUTED = RGBColor(71, 85, 105)
WHITE = RGBColor(255, 255, 255)
LINE = RGBColor(203, 213, 225)
BLUE = RGBColor(37, 99, 235)
GREEN = RGBColor(16, 185, 129)
VIOLET = RGBColor(124, 58, 237)
ROSE = RGBColor(225, 29, 72)
AMBER = RGBColor(245, 158, 11)
CYAN = RGBColor(8, 145, 178)


def bg(slide):
    rect = slide.shapes.add_shape(MSO_AUTO_SHAPE_TYPE.RECTANGLE, 0, 0, SLIDE_W, SLIDE_H)
    rect.fill.solid()
    rect.fill.fore_color.rgb = BG
    rect.line.fill.background()


def text_box(slide, text, x, y, w, h, size=24, color=INK, bold=False, align=PP_ALIGN.LEFT):
    box = slide.shapes.add_textbox(Inches(x), Inches(y), Inches(w), Inches(h))
    tf = box.text_frame
    tf.clear()
    tf.word_wrap = True
    tf.vertical_anchor = MSO_ANCHOR.TOP
    tf.margin_left = Inches(0.03)
    tf.margin_right = Inches(0.03)
    tf.margin_top = Inches(0.02)
    tf.margin_bottom = Inches(0.02)
    p = tf.paragraphs[0]
    p.alignment = align
    run = p.add_run()
    run.text = text
    run.font.name = "Aptos"
    run.font.size = Pt(size)
    run.font.bold = bold
    run.font.color.rgb = color
    return box


def bullets(slide, items, x, y, w, h, size=22, color=MUTED):
    box = slide.shapes.add_textbox(Inches(x), Inches(y), Inches(w), Inches(h))
    tf = box.text_frame
    tf.clear()
    tf.word_wrap = True
    tf.margin_left = Inches(0.05)
    tf.margin_right = Inches(0.05)
    tf.margin_top = Inches(0.02)
    tf.margin_bottom = Inches(0.02)
    for i, item in enumerate(items):
        p = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
        p.text = item
        p.level = 0
        p.font.name = "Aptos"
        p.font.size = Pt(size)
        p.font.color.rgb = color
        p.space_after = Pt(12)
    return box


def title(slide, heading, sub=None):
    text_box(slide, heading, 0.75, 0.45, 11.9, 0.65, 36, INK, True)
    if sub:
        text_box(slide, sub, 0.78, 1.18, 11.4, 0.45, 20, MUTED)


def card(slide, x, y, w, h, heading, body, accent=BLUE):
    shape = slide.shapes.add_shape(MSO_AUTO_SHAPE_TYPE.ROUNDED_RECTANGLE, Inches(x), Inches(y), Inches(w), Inches(h))
    shape.fill.solid()
    shape.fill.fore_color.rgb = WHITE
    shape.line.color.rgb = LINE
    shape.line.width = Pt(1.2)
    stripe = slide.shapes.add_shape(MSO_AUTO_SHAPE_TYPE.RECTANGLE, Inches(x), Inches(y), Inches(0.09), Inches(h))
    stripe.fill.solid()
    stripe.fill.fore_color.rgb = accent
    stripe.line.fill.background()
    text_box(slide, heading, x + 0.28, y + 0.2, w - 0.55, 0.4, 20, INK, True)
    text_box(slide, body, x + 0.28, y + 0.72, w - 0.55, h - 0.78, 15, MUTED)


def mini_phone(slide, x, y):
    outer = slide.shapes.add_shape(MSO_AUTO_SHAPE_TYPE.ROUNDED_RECTANGLE, Inches(x), Inches(y), Inches(3.15), Inches(5.55))
    outer.fill.solid()
    outer.fill.fore_color.rgb = RGBColor(17, 24, 39)
    outer.line.fill.background()
    screen = slide.shapes.add_shape(MSO_AUTO_SHAPE_TYPE.ROUNDED_RECTANGLE, Inches(x + 0.18), Inches(y + 0.2), Inches(2.79), Inches(5.15))
    screen.fill.solid()
    screen.fill.fore_color.rgb = WHITE
    screen.line.fill.background()
    text_box(slide, "Kiara", x + 0.55, y + 0.55, 2.0, 0.35, 22, INK, True, PP_ALIGN.CENTER)
    text_box(slide, "Mode: Local", x + 0.55, y + 1.12, 2.0, 0.25, 13, MUTED, False, PP_ALIGN.CENTER)
    labels = [("Parse screen", BLUE), ("Open app", LINE), ("Fill fields", LINE), ("Press Send", LINE), ("Verify done", GREEN)]
    yy = y + 1.72
    for label, color in labels:
        btn = slide.shapes.add_shape(MSO_AUTO_SHAPE_TYPE.ROUNDED_RECTANGLE, Inches(x + 0.45), Inches(yy), Inches(2.25), Inches(0.5))
        btn.fill.solid()
        btn.fill.fore_color.rgb = RGBColor(239, 246, 255) if color != LINE else RGBColor(241, 245, 249)
        btn.line.color.rgb = color if color != LINE else LINE
        text_box(slide, label, x + 0.58, yy + 0.14, 2.0, 0.18, 12.5, INK, True, PP_ALIGN.CENTER)
        yy += 0.72


def section_label(slide, label, x, y, color):
    pill = slide.shapes.add_shape(MSO_AUTO_SHAPE_TYPE.ROUNDED_RECTANGLE, Inches(x), Inches(y), Inches(2.4), Inches(0.48))
    pill.fill.solid()
    pill.fill.fore_color.rgb = color
    pill.line.fill.background()
    text_box(slide, label, x, y + 0.12, 2.4, 0.18, 12, WHITE, True, PP_ALIGN.CENTER)


def make_deck():
    prs = Presentation()
    prs.slide_width = SLIDE_W
    prs.slide_height = SLIDE_H
    blank = prs.slide_layouts[6]

    # 1
    slide = prs.slides.add_slide(blank)
    bg(slide)
    section_label(slide, "Android AI agent", 0.85, 0.72, BLUE)
    text_box(slide, "Kiara", 0.85, 1.55, 5.0, 0.8, 52, INK, True)
    text_box(slide, "A privacy-aware assistant that can understand Android screens and operate real apps.", 0.9, 2.55, 6.4, 1.1, 28, MUTED)
    card(slide, 0.9, 4.75, 3.0, 1.45, "Local first", "Private tasks run on-device.", GREEN)
    card(slide, 4.25, 4.75, 3.0, 1.45, "Cloud assist", "Hard app flows use a stronger backend.", BLUE)
    mini_phone(slide, 8.65, 0.85)

    # 2
    slide = prs.slides.add_slide(blank)
    bg(slide)
    title(slide, "The Problem", "Android automation is hard because every app is different.")
    card(slide, 0.9, 2.0, 3.55, 2.05, "Inconsistent apps", "Different layouts, labels, buttons, and flows.", ROSE)
    card(slide, 4.9, 2.0, 3.55, 2.05, "Noisy UI trees", "Raw accessibility data contains duplicates and layout noise.", AMBER)
    card(slide, 8.9, 2.0, 3.55, 2.05, "Hard to stop", "Agents often finish too early or keep acting after success.", VIOLET)
    text_box(slide, "Kiara turns messy screens into reliable one-step actions.", 1.3, 5.45, 10.6, 0.6, 28, INK, True, PP_ALIGN.CENTER)

    # 3
    slide = prs.slides.add_slide(blank)
    bg(slide)
    title(slide, "How Kiara Works", "One loop. One action. Fresh verification.")
    card(slide, 0.85, 1.95, 2.75, 1.55, "1. Capture", "Read the current app screen.", BLUE)
    card(slide, 3.85, 1.95, 2.75, 1.55, "2. Compress", "Keep useful controls only.", CYAN)
    card(slide, 6.85, 1.95, 2.75, 1.55, "3. Act", "Return one JSON action.", VIOLET)
    card(slide, 9.85, 1.95, 2.75, 1.55, "4. Verify", "Capture the next screen.", GREEN)
    text_box(slide, '{"action":"click","id":18}', 1.0, 4.9, 3.4, 0.45, 26, BLUE, True)
    text_box(slide, '{"action":"set_text","id":6,"text":"hello"}', 4.0, 4.9, 5.4, 0.45, 24, CYAN, True)
    text_box(slide, '{"action":"push_notification","message":"done"}', 2.4, 5.85, 8.6, 0.45, 24, GREEN, True, PP_ALIGN.CENTER)

    # 4
    slide = prs.slides.add_slide(blank)
    bg(slide)
    title(slide, "Robust UI Tree", "The model gets stable handles, not raw screen clutter.")
    card(slide, 0.9, 1.9, 3.65, 1.4, "Labels + roles", "button, input, list, text", BLUE)
    card(slide, 4.85, 1.9, 3.65, 1.4, "Resource IDs", "gmail:id/send, maps:id/search", CYAN)
    card(slide, 8.8, 1.9, 3.65, 1.4, "State flags", "focused, selected, disabled", GREEN)
    text_box(slide, "Example model view", 1.05, 4.15, 3.2, 0.35, 24, INK, True)
    text_box(slide, '{"id":5,"role":"input","label":"To","res":"...:id/peoplekit_to"}', 1.05, 4.75, 10.8, 0.4, 23, MUTED)
    text_box(slide, '{"id":9,"role":"button","label":"Send","res":"...:id/send"}', 1.05, 5.35, 10.8, 0.4, 23, MUTED)

    # 5
    slide = prs.slides.add_slide(blank)
    bg(slide)
    title(slide, "What Kiara Can Do", "Demo-ready workflows.")
    bullets(
        slide,
        [
            "Send messages in WhatsApp, SMS, or Instagram",
            "Compose and send Gmail messages",
            "Start navigation in maps",
            "Run timed tasks from a foreground service",
            "Create one-shot notification rules",
            "Use a small user database for contacts and emails",
        ],
        1.15,
        1.85,
        11.2,
        4.7,
        27,
    )

    # 6
    slide = prs.slides.add_slide(blank)
    bg(slide)
    title(slide, "Local + Cloud", "A practical split between privacy and capability.")
    card(slide, 1.0, 2.0, 5.2, 3.0, "Local mode", "Runs simple actions on-device.\n\nBest for private and repeatable tasks.", GREEN)
    card(slide, 7.1, 2.0, 5.2, 3.0, "Cloud mode", "Uses a stronger backend for complex apps.\n\nUseful for debugging and learning rulebooks.", BLUE)
    text_box(slide, "The user can switch modes inside Kiara.", 2.3, 5.85, 8.8, 0.45, 26, INK, True, PP_ALIGN.CENTER)

    # 7
    slide = prs.slides.add_slide(blank)
    bg(slide)
    title(slide, "Safety Guardrails", "The agent is not allowed to trust itself blindly.")
    bullets(
        slide,
        [
            "Fresh accessibility tree before every step",
            "Blocks typing into Kiara's own instruction box",
            "Email cannot finish until Gmail Send was clicked",
            "Navigation only finishes when active navigation is visible",
            "Event rules are one-shot so they do not reply forever",
        ],
        1.15,
        1.9,
        11.2,
        4.5,
        28,
    )

    # 8
    slide = prs.slides.add_slide(blank)
    bg(slide)
    title(slide, "Architecture", "Phone-first, with optional backend support.")
    card(slide, 0.85, 1.75, 3.55, 1.55, "Android app", "UI, logs, mode switch, user database", BLUE)
    card(slide, 4.9, 1.75, 3.55, 1.55, "Accessibility service", "Capture screen and perform actions", GREEN)
    card(slide, 8.95, 1.75, 3.55, 1.55, "Parser", "Compact model-friendly UI tree", CYAN)
    card(slide, 2.85, 4.25, 3.55, 1.55, "Local model", "LiteRT on-device reasoning", VIOLET)
    card(slide, 6.95, 4.25, 3.55, 1.55, "FastAPI backend", "Cloud model and rulebook creation", AMBER)

    # 9
    slide = prs.slides.add_slide(blank)
    bg(slide)
    title(slide, "Demo Scenarios", "Good judging flows.")
    bullets(
        slide,
        [
            "Email Sarah: fetch profile, open Gmail, fill To/body, send",
            "Navigate to Milan: open maps, search, start route",
            "Message Marco at 18:00: schedule and trigger later",
            "If Marco texts: create a notification rule and reply once",
            "Train app: type station, select app suggestion, continue",
        ],
        1.15,
        1.85,
        11.1,
        4.7,
        28,
    )

    # 10
    slide = prs.slides.add_slide(blank)
    bg(slide)
    title(slide, "Why It Matters", "Kiara makes existing Android apps AI-operable.")
    text_box(slide, "Instead of building a new app for every task, Kiara learns to use the apps people already have.", 1.25, 2.1, 10.8, 1.0, 34, INK, True, PP_ALIGN.CENTER)
    card(slide, 1.0, 4.45, 3.5, 1.35, "Privacy-aware", "Local mode for sensitive tasks", GREEN)
    card(slide, 4.9, 4.45, 3.5, 1.35, "General", "Works through real UI screens", BLUE)
    card(slide, 8.8, 4.45, 3.5, 1.35, "Extensible", "Rulebooks improve hard apps", VIOLET)
    text_box(slide, "Thank you", 4.75, 6.35, 3.8, 0.5, 30, BLUE, True, PP_ALIGN.CENTER)

    OUT_DIR.mkdir(exist_ok=True)
    prs.save(PPTX_PATH)
    print(PPTX_PATH)


if __name__ == "__main__":
    make_deck()
