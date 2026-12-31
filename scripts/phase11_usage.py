"""USD per million tokens. DeepSeek uses conservative peak rates, not billed totals."""
PRICES = {
    "deepseek-v4-pro": ("1.32", "0.044", "3.96"),
    "deepseek-flash": ("0.30", "0.006", "1.20"),
    "gemini-3.5-flash-lite": ("0.30", "0.03", "2.50"),
    "gemini-3.1-flash-lite": ("0.25", "0.025", "1.50"),
}

def estimate(model, prompt, cached, output):
    # Only legacy Gemini captures lack the model field.
    miss, hit, completion = map(float, PRICES[model or "gemini-3.5-flash-lite"])
    cached = cached or 0
    if not 0 <= cached <= prompt or output < 0:
        raise ValueError("Invalid token counts")
    return ((prompt - cached) * miss + cached * hit + output * completion) / 1e6
