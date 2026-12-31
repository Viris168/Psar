"""Read-only validation of M3.31 evidence."""
import preflight
from m330 import review

if __name__ == "__main__":
    review.review(preflight)
