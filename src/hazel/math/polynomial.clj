(ns hazel.math.polynomial
  "Sparse multivariate polynomials with exponent-vector keys and exact coefficients.
  Operations retain rational arithmetic and enforce explicit expansion budgets."
  (:require [hazel.math.numeric :as n]
            [hazel.math.probability :as probability]))

(def term-limit 100000)

(defn clean [polynomial]
  (when (> (count polynomial) term-limit) (n/fail "Polynomial term budget exceeded" {}))
  (let [terms (into {} (remove (comp zero? val)) polynomial)]
    (when (> (count (set (map count (keys terms)))) 1)
      (n/fail "Polynomial terms must belong to a single variable ring" {}))
    terms))

(defn constant [dimensions value]
  (if (zero? value) {} {(vec (repeat dimensions 0)) value}))

(defn variable [dimensions index]
  (when-not (< -1 index dimensions) (n/fail "Polynomial variable out of range" {}))
  {(assoc (vec (repeat dimensions 0)) index 1) 1N})

(defn monomial [exponents]
  (doseq [e exponents] (n/natural! :exponent e))
  {(vec exponents) 1N})

(defn add [a b] (clean (merge-with +' a b)))
(defn scale [value p] (clean (into {} (map (fn [[m c]] [m (*' value c)])) p)))

(defn multiply [a b]
  (when (> (* (count a) (count b)) (* 4 term-limit))
    (n/fail "Polynomial product expansion budget exceeded" {}))
  (clean (reduce (fn [result [[ma ca] [mb cb]]]
                   (n/same-size! ma mb)
                   (let [exponents (mapv +' ma mb)]
                     (doseq [e exponents] (n/natural! :exponent e))
                     (update result exponents (fnil +' 0N) (*' ca cb))))
                 {} (for [a a b b] [a b]))))

(defn power [p exponent dimensions]
  (n/natural! :exponent exponent)
  (when (> exponent 32) (n/fail "Polynomial exponent exceeds 32" {}))
  (loop [exponent exponent base p result (constant dimensions 1N)]
    (if (zero? exponent) result
        (recur (quot exponent 2)
               (if (> exponent 1) (multiply base base) base)
               (if (odd? exponent) (multiply result base) result)))))

(defn- integer-power [x exponent]
  (loop [exponent exponent base x result 1N]
    (if (zero? exponent) result
        (recur (quot exponent 2) (if (> exponent 1) (*' base base) base)
               (if (odd? exponent) (*' result base) result)))))

(defn evaluate [p state]
  (reduce +' 0N
          (for [[exponents coefficient] p]
            (do (n/same-size! exponents state)
                (*' coefficient (reduce *' 1N (map integer-power state exponents)))))))

(defn derivative [p index]
  (clean (reduce-kv (fn [result exponents coefficient]
                      (let [order (get exponents index)]
                        (when (nil? order) (n/fail "Polynomial derivative variable out of range" {}))
                        (if (zero? order) result
                            (assoc result (update exponents index dec) (*' coefficient order))))) {} p)))

(defn shift-monomial [exponents delta]
  ;; Expand f(x+delta) one variable at a time. Negative stoichiometric changes
  ;; are ordinary polynomial shifts; disabled reactions later multiply by zero.
  (n/same-size! exponents delta)
  (let [dimensions (count exponents)]
    (reduce multiply (constant dimensions 1N)
            (map-indexed
             (fn [i order]
               (into {} (for [k (range (inc order))
                              :let [coefficient (*' (probability/choose order k)
                                                    (integer-power (delta i) (- order k)))]
                              :when (not (zero? coefficient))]
                          [(assoc (vec (repeat dimensions 0)) i k) coefficient]))) exponents))))

(defn shift [p delta]
  (reduce add {} (map (fn [[exponents coefficient]] (scale coefficient (shift-monomial exponents delta))) p)))

(defn degree [p] (reduce max 0 (map #(reduce +' %) (keys p))))

(defn basis
  "All monomials up to a total degree, ordered by degree then lexicographically."
  [dimensions maximum-order]
  ;; Check the combinatorial size before constructing weak compositions.
  ;; A small degree is not enough protection when species count is large.
  (n/natural! :dimensions dimensions) (n/natural! :maximum-order maximum-order)
  (when (or (zero? dimensions) (> maximum-order 12)
            (> (probability/choose (+ dimensions maximum-order) maximum-order) 10000))
    (n/fail "Moment basis exceeds supported dimension or size" {}))
  ;; Enumerate lexicographic weak compositions without recursion over the
  ;; number of variables. The suffix mass identifies the next incrementable
  ;; coordinate; the remaining mass moves to the final coordinate.
  (letfn [(successor [current]
            (loop [i (- dimensions 2) suffix (peek current)]
              (cond
                (neg? i) nil
                (pos? suffix)
                (assoc (into (subvec current 0 i) (repeat (- dimensions i) 0))
                       i (inc (current i)) (dec dimensions) (dec suffix))
                :else (recur (dec i) (+ suffix (current i))))))
          (of-degree [total]
            (loop [current (assoc (vec (repeat dimensions 0)) (dec dimensions) total)
                   result []]
              (if (nil? current) result
                  (recur (successor current) (conj result current)))))]
    (vec (mapcat of-degree (range (inc maximum-order))))))


(defn unit-range
  "Exact Bernstein hull of a sparse univariate polynomial on [0,1].
  Reject multivariate, non-rational, or over-budget inputs rather than
  silently projecting them or switching to floating point."
  [p]
  (when-not (and (map? p) (<= (count p) 33)
                 (every? (fn [[e c]]
                           (and (vector? e) (= 1 (count e))
                                (integer? (first e)) (<= 0 (first e) 32)
                                (or (integer? c) (ratio? c)))) p))
    (n/fail "Expected bounded sparse univariate rational polynomial" {}))
  (let [degree (reduce max 0 (map first (keys p)))
        coefficients (mapv #(get p [%] 0N) (range (inc degree)))
        ;; r_i=C(k,i)/C(degree,i), r_0=1. The next ratio is
        ;; r_i*(k-i)/(degree-i), with positive denominator for i<k.
        ;; Exact rational arithmetic avoids repeated binomial products.
        bernstein (mapv (fn [k]
                          (loop [i 0 ratio 1N total 0N]
                            (let [coefficient (coefficients i)
                                  total (if (zero? coefficient) total
                                            (+' total (*' coefficient ratio)))]
                              (if (= i k) total
                                  (recur (inc i)
                                         (*' ratio (/ (- k i) (- degree i)))
                                         total)))))
                        (range (inc degree)))]
    {:bernstein bernstein :bounds [(apply min bernstein) (apply max bernstein)]}))


(defn bounded-integer-root-multiset
  "Recover an exact sorted integer-root multiset from descending monic
  coefficients by repeated synthetic division on a bounded alphabet.
  Return nil if the polynomial cannot be fully factored on that alphabet.
  A full coefficient vector is required; a moment prefix alone is not a witness."
  [coefficients radius]
  (when-not (and (vector? coefficients) (<= 1 (count coefficients) 17)
                 (every? integer? coefficients) (= 1 (first coefficients))
                 (integer? radius) (<= 0 radius 16))
    (n/fail "Expected bounded integer monic polynomial and root alphabet" {}))
  (loop [remaining coefficients x (- radius) roots []]
    (cond
      (= [1] remaining) roots
      (> x radius) nil
      :else
      (let [division (vec (reductions (fn [acc c] (+' c (*' x acc))) remaining))]
        (if (zero? (peek division))
          (recur (pop division) x (conj roots x))
          (recur remaining (inc x) roots))))))

(defn toeplitz-shape-witness
  "Find a negative order-two Toeplitz minor for a strictly positive finite
  rational coefficient vector, or return nil after checking every relevant
  translated minor. The off-support coefficients are zero. A negative minor
  needs both off-diagonal entries positive, so the finite witness search is
  sufficient for this domain. Does not assert higher-order total positivity."
  [coefficients]
  (when-not (and (vector? coefficients) (<= 1 (count coefficients) 64)
                 (every? #(and (or (integer? %) (ratio? %)) (pos? %))
                         coefficients))
    (n/fail "Expected 1..64 strictly positive exact coefficients" {}))
  (let [size (count coefficients)]
    (first
      (for [d (range 1 size) j (range d size) k (range (inc j) size)
            :let [a (coefficients j) b (coefficients k)
                  c (coefficients (- j d)) e (coefficients (- k d))
                  determinant (-' (*' a e) (*' b c))]
            :when (neg? determinant)]
        {:rows [0 d] :columns [j k] :entries [[a b] [c e]]
         :determinant determinant}))))

(defn- exact-rational? [x] (or (integer? x) (ratio? x)))

(defn- interval-variation [coefficients a b]
  (let [degree (dec (count coefficients))
        transformed
        (reduce (fn [out [k c]]
                  (reduce (fn [row [i j]]
                            (update row (+ i j) +'
                                    (*' c (probability/choose k i)
                                        (integer-power a (- k i))
                                        (integer-power b i)
                                        (probability/choose (- degree k) j))))
                          out (for [i (range (inc k)) j (range (inc (- degree k)))] [i j])))
                (vec (repeat (inc degree) 0N)) (map-indexed vector coefficients))
        signs (map pos? (remove zero? transformed))]
    (count (filter (fn [[x y]] (not= x y)) (partition 2 1 signs)))))

(defn interval-subdivision-variation
  "Exact rational Descartes bounds before and after one open-interval split.
  The midpoint multiplicity is accounted for separately from both open
  subintervals. A positive bound is not a root-existence proof."
  [coefficients a b]
  (when-not (and (vector? coefficients) (<= 1 (count coefficients) 33)
                 (every? exact-rational? coefficients)
                 (some (complement zero?) coefficients)
                 (exact-rational? a) (exact-rational? b) (< a b))
    (n/fail "Expected nonzero bounded exact polynomial and increasing rational interval" {}))
  (let [cs (vec (reverse (drop-while zero? (reverse coefficients))))
        degree (dec (count cs))
        midpoint (/ (+' a b) 2)
        translated (mapv (fn [j]
                          (reduce +' 0N
                                  (for [k (range j (inc degree))]
                                    (*' (cs k) (probability/choose k j)
                                        (integer-power midpoint (- k j))))))
                        (range (inc degree)))
        multiplicity (count (take-while zero? translated))
        parent (interval-variation cs a b)
        left (interval-variation cs a midpoint)
        right (interval-variation cs midpoint b)
        combined (+ left right multiplicity)]
    {:parent parent :left left :right right :midpoint midpoint
     :midpoint-multiplicity multiplicity :combined combined :slack (- parent combined)}))


(defn finite-sample-newton
  "Unique minimum-degree polynomial over Q through the given consecutive
  samples at indices 0,...,n-1. Coefficients multiply generalized
  binomial(x,k); degree nil denotes the zero polynomial. No assumption
  about future samples is made."
  [samples]
  (when-not (and (vector? samples) (<= 1 (count samples) 64)
                 (every? exact-rational? samples))
    (n/fail "Expected 1..64 exact rational samples" {}))
  (let [coefficients
        (loop [row samples out []]
          (if (empty? row) out
              (recur (mapv -' (subvec row 1) (pop row))
                     (conj out (first row)))))]
    {:coefficients coefficients
     :degree (last (keep-indexed (fn [i c] (when-not (zero? c) i)) coefficients))}))

(defn evaluate-finite-sample-newton
  "Evaluate consecutive-sample Newton coefficients at an exact rational x."
  [coefficients x]
  (when-not (and (vector? coefficients) (<= 1 (count coefficients) 64)
                 (every? exact-rational? coefficients) (exact-rational? x))
    (n/fail "Expected bounded Newton coefficients and exact rational point" {}))
  (loop [k 0 basis 1N total 0N]
    (if (= k (count coefficients)) total
        (recur (inc k) (/ (*' basis (-' x k)) (inc k))
               (+' total (*' basis (coefficients k)))))))
