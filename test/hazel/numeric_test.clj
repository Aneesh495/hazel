(ns hazel.numeric-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.numeric :as n]))

(deftest compensated-sums
  (is (= 1.0 (n/sum [1.0e16 1.0 -1.0e16])))
  (is (= 0.0 (n/sum [])))
  (is (= 32.0 (n/dot [1 2 3] [4 5 6])))
  (is (thrown? clojure.lang.ExceptionInfo (n/dot [1] [1 2])))
  (is (= [5 8] (n/axpy 2 [1 2] [3 4]))))

(deftest validation
  (doseq [bad [nil "1" ##NaN ##Inf ##-Inf]]
    (is (thrown? clojure.lang.ExceptionInfo (n/finite! :x bad))))
  (doseq [bad [-1 1/2 1.2 nil]]
    (is (thrown? clojure.lang.ExceptionInfo (n/natural! :x bad))))
  (is (= 2 (n/natural! :x 2)))
  (is (thrown? clojure.lang.ExceptionInfo (n/positive! :x 0)))
  (is (thrown? clojure.lang.ExceptionInfo (n/tolerance! 1))))

(deftest probability-contracts
  (is (= [0.2 0.8] (n/probability-vector! [0.2 0.8])))
  (is (= [0.2 0.3] (n/probability-vector! [0.2 0.3] true)))
  (doseq [p [[] [0.2] [-0.1 1.1] [##NaN] [2]]]
    (is (thrown? clojure.lang.ExceptionInfo (n/probability-vector! p))))
  (is (= {:probabilities [0.25 0.75] :normalizer 4.0} (n/normalize [1 3])))
  (is (thrown? clojure.lang.ExceptionInfo (n/normalize [0 0])))
  (is (n/close? 1.0 (n/sum (:probabilities (n/log-normalize [-1000 -1001])))))
  (is (= ##-Inf (n/log-sum-exp [##-Inf ##-Inf])))
  (is (thrown? clojure.lang.ExceptionInfo (n/log-normalize [##-Inf]))))

(deftest normalize-does-not-overflow-the-reciprocal-of-tiny-mass
  (let [unit Double/MIN_VALUE
        total (* 4.0 unit)]
    (is (= {:probabilities [0.25 0.0 0.75] :normalizer total}
           (n/normalize [unit 0.0 (* 3.0 unit)])))
    (is (= {:probabilities [1.0] :normalizer unit}
           (n/normalize [unit])))))

(deftest linspace-preserves-finite-extreme-endpoints
  (let [m Double/MAX_VALUE
        forward (n/linspace (- m) m 5)
        backward (n/linspace m (- m) 5)]
    (is (= [(- m) (- (/ m 2.0)) 0.0 (/ m 2.0) m] forward))
    (is (= (vec (reverse forward)) backward))
    (is (every? n/finite? forward))
    (is (= [m m] (n/linspace m m 2)))
    (is (every? true? (map n/close? [-3.0 -1.0 1.0 3.0] (n/linspace -3.0 3.0 4))))
    (is (= [1.0 2.0 3.0] (n/linspace 1.0 3.0 3)))))

(deftest euclidean-norm-does-not-square-extreme-coordinates
  (is (= 5.0 (n/l2 [3.0 4.0])))
  (is (= 0.0 (n/l2 [])))
  (is (= 1.0e308 (n/l2 [1.0e308])))
  (is (= 1.0e-300 (n/l2 [-1.0e-300])))
  (is (n/close? 1.4142135623730951 (/ (n/l2 [1.0e308 1.0e308]) 1.0e308) 1.0e-15 1.0e-15))
  (is (n/close? 1.4142135623730951 (/ (n/l2 [1.0e-300 1.0e-300]) 1.0e-300) 1.0e-15 1.0e-15))
  (is (= Double/MIN_VALUE (n/l2 [Double/MIN_VALUE 0.0]))))

(deftest centered-pair-moments-match-exact-offset-oracle
  (doseq [k (range 0 52 3)
          a (range -3 4)
          b (range -3 4)]
    (let [x [a b (- a) 2]
          y [b a 3 (- b)]
          n (count x)
          exact (fn [xs ys]
                  (- (/ (reduce + (map * xs ys)) n)
                     (* (/ (reduce + xs) n) (/ (reduce + ys) n))))
          offset (Math/pow 2.0 k)
          out (n/centered-pair-moments (mapv #(+ offset %) x)
                                       (mapv #(- % offset) y))]
      (is (= n (:count out)))
      (is (n/close? (double (exact x x)) (:variance-x out) 1e-12 1e-12))
      (is (n/close? (double (exact y y)) (:variance-y out) 1e-12 1e-12))
      (is (n/close? (double (exact x y)) (:covariance out) 1e-12 1e-12))))
  (is (= {:count 1 :variance-x 0.0 :variance-y 0.0 :covariance 0.0}
         (n/centered-pair-moments [7.0] [-3.0])))
  (doseq [[x y] [[[] []] [[1] []] [[##NaN] [1]] [[##Inf] [3]]]]
    (is (thrown? clojure.lang.ExceptionInfo (n/centered-pair-moments x y)))))

(deftest log-normalization-preserves-mass-at-large-common-offsets
  (doseq [offset [0.0 1e300 -1e300]]
    (let [result (n/log-normalize [offset ##-Inf offset offset])]
      (is (= [(/ 1.0 3.0) 0.0 (/ 1.0 3.0) (/ 1.0 3.0)] (:probabilities result)))
      (is (n/close? 1.0 (n/sum (:probabilities result))))
      (is (= (n/log-sum-exp [offset ##-Inf offset offset]) (:log-normalizer result)))))
  (let [original (:probabilities (n/log-normalize [0.0 -2.0 -4.0]))
        shifted (:probabilities (n/log-normalize [1000.0 998.0 996.0]))]
    (is (= original shifted)))
  (doseq [input [[] [##-Inf ##-Inf] [##NaN] [##Inf]]]
    (is (thrown? clojure.lang.ExceptionInfo (n/log-normalize input)))))


(deftest compensated-sum-replays-exact-finite-overflowed-intermediates
  (let [m Double/MAX_VALUE]
    (is (= m (n/sum [m m (- m)])))
    (is (= (- m) (n/sum [(- m) (- m) m])))
    (is (= 1.0 (n/sum [m m (- m) (- m) 1.0])))
    (is (= Double/MIN_VALUE (n/sum [m m (- m) (- m) Double/MIN_VALUE])))
    (is (= ##Inf (n/sum [m m])))))

(deftest dot-recovers-cancelled-overflowing-finite-products
  (let [m Double/MAX_VALUE]
    (is (= 0.0 (n/dot [m m] [2.0 -2.0])))
    (is (= 1.0 (n/dot [m m 1.0] [2.0 -2.0 1.0])))
    (is (= Double/MIN_VALUE (n/dot [m m Double/MIN_VALUE] [2.0 -2.0 1.0])))
    (is (= ##Inf (n/dot [m] [2.0])))
    (is (= 32.0 (n/dot [1 2 3] [4 5 6])))))

(deftest dot-recovers-aggregate-underflowed-finite-products
  (let [a 1.0e-162
        unit Double/MIN_VALUE]
    (is (= 0.0 (* a a)))
    ;; Each individual multiplication rounds to zero, but their sum
    ;; rounds once to the smallest positive represented double.
    (is (= unit (n/dot [a a a a] [a a a a])))
    (is (= (- unit) (n/dot [a a a a] [(- a) (- a) (- a) (- a)])))
    (is (= 0.0 (n/dot [a a a a] [a (- a) a (- a)])))
    (is (= 0.0 (n/dot [a a] [a a])))
    (is (= (* 2.0 unit) (n/dot (repeat 10 a) (repeat 10 a))))
    (is (= unit (n/dot [0.0 a a a a] [a a a a a])))))


(deftest bounded-median-range-matches-labeled-oracle
  ;; Enumerate labeled draws independently then collapse permutations.
  (let [all (set (for [a (range -3 4) b (range -3 4)
                       c (range -3 4) d (range -3 4)]
                   (vec (sort [a b c d]))))
        keyfn (fn [v] [(reduce + v) (reduce + (map #(* % %) v))])
        groups (group-by keyfn all)]
    (doseq [[[s q] vs] groups]
      (let [v (n/bounded-median-witness-range 4 s q)
            mids (map #(+ (nth % 1) (nth % 2)) vs)]
        (is (= (count vs) (:count v)))
        (is (= (apply min mids) (:minimum-median2 v)))
        (is (= (apply max mids) (:maximum-median2 v)))
        (is (contains? (set vs) (:minimum-witness v)))
        (is (contains? (set vs) (:maximum-witness v))))))
  (let [r (n/bounded-median-witness-range 4 -6 18)]
    (is (= 2 (:count r)))
    (is (= -4 (:minimum-median2 r)))
    (is (= -3 (:maximum-median2 r))))
  (is (nil? (n/bounded-median-witness-range 4 0 1)))
  (is (thrown? clojure.lang.ExceptionInfo (n/bounded-median-witness-range 8 0 1))))

(deftest close-extreme-finite-values-do-not-compare-two-overflows
  (let [m Double/MAX_VALUE]
    (is (false? (n/close? m (- m) 0.0 1.5)))
    (is (true? (n/close? m (- m) 0.0 2.0)))
    (is (false? (n/close? (- m) m (/ m 4.0) 1.5)))
    (is (true? (n/close? m (- m) (/ m 2.0) 1.5)))
    (is (true? (n/close? m m 0.0 0.0)))))

(deftest euclidean-norm-rounds-subnormal-total-only-once
  (let [u Double/MIN_VALUE]
    (is (= (* 2.0 u) (n/l2 [u u u u])))
    (is (= (* 3.0 u) (n/l2 (repeat 9 (- u)))))
    (is (= (* 5.0 u) (n/l2 [(* 3.0 u) (* 4.0 u)])))
    (is (= u (n/l2 [u u])))
    (is (= 5.0 (n/l2 [3.0 4.0])))
    (is (= ##Inf (n/l2 [Double/MAX_VALUE Double/MAX_VALUE])))))


(deftest hinge-majorization-agrees-with-independent-top-prefix-oracle
  (letfn [(samples [n lo]
            (if (zero? n) [[]]
                (for [x (range lo 7)
                      tail (samples (dec n) x)] (into [x] tail))))
          (relation [a b]
            (let [gaps (map - (reductions + (reverse a)) (reductions + (reverse b)))
                  pos (some pos? gaps) neg (some neg? gaps)]
              (cond (and pos neg) :incomparable pos :first-majorizes
                    neg :second-majorizes :else :equal)))]
    (let [groups (mapcat #(vals (group-by (fn [v] (reduce + v)) (samples % 0))) (range 1 6))
          pairs (for [g groups a g b g] [a b])
          results (mapv (fn [[a b]]
                          (let [result (n/finite-hinge-comparison a b)
                                expected (relation a b)]
                            (is (= expected (:relation result)))
                            (is (= (sort (distinct (concat a b))) (map first (:breakpoints result))))
                            result)) pairs)]
      (is (= 13933 (count results)))
      (is (= 1990 (count (filter #(= :incomparable (:relation %)) results))))))
  (let [result (n/finite-hinge-comparison [0 3 3] [1 1 4])]
    (is (= :incomparable (:relation result)))
    (is (= [1 1] (:positive-witness result)))
    (is (= [3 -1] (:negative-witness result))))
  (is (= :first-majorizes (:relation (n/finite-hinge-comparison [1/2 3/2] [1 1]))))
  (is (thrown? clojure.lang.ExceptionInfo (n/finite-hinge-comparison [1] [2])))
  (is (thrown? clojure.lang.ExceptionInfo (n/finite-hinge-comparison [1.0] [1.0]))))


(deftest linspace-rounds-subnormal-interpolants-only-once
  (let [u Double/MIN_VALUE]
    ;; Integer subnormal units make midpoint and quarter-point rounding
    ;; independently checkable, including ties to the even significand.
    (doseq [a (range -8 9) b (range -8 9) n [3 5]]
      (let [expected (mapv (fn [i]
                             (* u (Math/rint (/ (+ (* a (- (dec n) i)) (* b i))
                                                  (double (dec n))))))
                           (range n))]
        (is (= expected (n/linspace (* a u) (* b u) n)))))
    (is (= [u (* 2.0 u) (* 2.0 u)] (n/linspace u (* 2.0 u) 3)))
    (is (= [1.0 2.0 3.0] (n/linspace 1.0 3.0 3)))))

(deftest axpy-recovers-finite-fused-product-cancellation
  (let [m Double/MAX_VALUE
        u Double/MIN_VALUE]
    (is (= [m (- m)] (n/axpy 2.0 [m (- m)] [(- m) m])))
    (is (= [(* 2.0 u) (* -2.0 u)] (n/axpy 0.5 [u (- u)] [u (- u)])))
    (is (= [5 8] (n/axpy 2 [1 2] [3 4])))
    (is (= [5/6] (n/axpy 1/2 [1] [1/3])))
    (is (= [4.0] (n/axpy 0.5 [4.0] [2.0])))))

(deftest dot-replays-cancelled-normal-products-before-rounding
  (doseq [k (range 27 32)
          sign [1.0 -1.0]]
    (let [e (Math/scalb (double 1.0) (int (- k)))
          a (+ 1.0 e) b (- 1.0 e)
          expected (* sign (- (* e e)))]
      (is (= 1.0 (* a b)))
      (is (= expected (n/dot [a 1.0] [(* sign b) (- sign)])))))
  (is (= 0.0 (n/dot [2.0 2.0] [3.0 -3.0])))
  (is (= 32.0 (n/dot [1 2 3] [4 5 6]))))


(deftest subset-monotonicity-is-not-positive-mobius-expansion
  (doseq [n (range 1 4)
          :let [size (bit-shift-left 1 n)]
          mask (range (bit-shift-left 1 size))]
    (let [values (mapv #(if (bit-test mask %) 1 0) (range size))
          comparable (for [a (range size) b (range size)
                           :when (= a (bit-and a b))]
                       (<= (values a) (values b)))
          literal (mapv (fn [s]
                          (reduce + (for [t (range (inc s))
                                          :when (= t (bit-and t s))]
                                      (* (if (even? (Long/bitCount (bit-xor s t))) 1 -1)
                                         (values t)))))
                        (range size))
          result (n/subset-monotonicity-witness n values)]
      (is (= (every? true? comparable) (:monotone? result)))
      (is (= (every? #(>= % 0) literal) (:nonnegative? result)))
      (when-let [[a b] (:violating-edge result)]
        (is (> (values a) (values b))))
      (when-let [[s v] (:negative-coefficient result)]
        (is (= v (literal s)))
        (is (neg? v)))))
  (is (= {:monotone? true :violating-edge nil :nonnegative? false
          :negative-coefficient [3 -1]}
         (n/subset-monotonicity-witness 2 [0 1 1 1])))
  (is (thrown? clojure.lang.ExceptionInfo (n/subset-monotonicity-witness 2 [0 1])))
  (is (thrown? clojure.lang.ExceptionInfo (n/subset-monotonicity-witness 1 [0 1.0]))))


(deftest paired-population-moments-round-subnormal-total-only-once
  (let [a 2.0e-162
        u Double/MIN_VALUE
        xs [a (- a) a (- a)]
        ys (mapv - xs)
        same (n/centered-pair-moments xs xs)
        opposite (n/centered-pair-moments xs ys)]
    (is (= u (:variance-x same)))
    (is (= u (:variance-y same)))
    (is (= u (:covariance same)))
    (is (= (- u) (:covariance opposite)))
    (is (= 1.0 (:variance-x (n/centered-pair-moments [0.0 2.0] [0.0 2.0]))))))


(deftest subnormal-grid-rational-index-ties-are-rounded-once
  (let [u Double/MIN_VALUE]
    (is (= [0.0 0.0 u (* 2.0 u) (* 2.0 u) (* 2.0 u)
            (* 3.0 u) (* 4.0 u) (* 4.0 u) (* 4.0 u) (* 5.0 u)]
           (n/linspace 0.0 (* 5.0 u) 11)))
    (doseq [a (range -8 9) b (range -8 9) size (range 2 18)]
      (let [last-index (dec size)
            expected (mapv (fn [i]
                             (* u (Math/rint (double (/ (+ (* a (- last-index i)) (* b i))
                                                        last-index)))))
                           (range size))]
        (is (= expected (n/linspace (* a u) (* b u) size)))))))

(deftest log-sum-preserves-small-shifted-tail
  (doseq [tail [-40.0 -100.0 -745.0]]
    (let [expected (Math/log1p (Math/exp tail))]
      (is (pos? expected))
      (is (= expected (n/log-sum-exp [0.0 tail])))
      (is (= expected (n/log-sum-exp [tail 0.0])))
      (is (= expected (:log-normalizer (n/log-normalize [0.0 tail]))))))
  (is (= (Math/log 2.0) (n/log-sum-exp [0.0 0.0])))
  (is (= 0.0 (n/log-sum-exp [0.0 ##-Inf]))))


(deftest nonnegative-contract-rejects-exact-negative-values-before-rounding
  (let [tiny-decimal (bigdec "1e-400")
        tiny-rational (/ 1N (reduce *' 1N (repeat 400 10N)))]
    (doseq [tiny [tiny-decimal tiny-rational]]
      (is (zero? (double tiny)))
      (is (neg? (- tiny)))
      (is (thrown? clojure.lang.ExceptionInfo (n/nonnegative! :weight (- tiny))))
      (is (thrown? clojure.lang.ExceptionInfo (n/probability-vector! [1 (- tiny)])))
      (is (thrown? clojure.lang.ExceptionInfo (n/normalize [1 (- tiny)])))
      (is (= 0.0 (n/nonnegative! :weight tiny)))))
  (is (zero? (n/nonnegative! :weight -0.0)))
  (is (= [1.0 0.0] (n/probability-vector! [1.0 0.0]))))
